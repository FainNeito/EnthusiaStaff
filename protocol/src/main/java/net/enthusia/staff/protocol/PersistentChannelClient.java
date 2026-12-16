package net.enthusia.staff.protocol;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import javax.crypto.SecretKey;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

public final class PersistentChannelClient implements AutoCloseable {
    public record Configuration(
            String backendId,
            String host,
            int port,
            SecretKey backendKey,
            String proxyId,
            SecretKey proxyKey,
            SSLContext tlsContext
    ) {
        public Configuration {
            if (backendId == null || backendId.isBlank() || host == null || host.isBlank()
                    || port < 1 || port > 65_535 || backendKey == null || proxyId == null || proxyId.isBlank()
                    || proxyKey == null || tlsContext == null) {
                throw new IllegalArgumentException("persistent channel client configuration is invalid");
            }
        }
    }

    private static final int PROTOCOL_VERSION = 1;
    private static final int CONNECT_TIMEOUT_MILLIS = 5_000;
    private static final int HANDSHAKE_TIMEOUT_MILLIS = 10_000;
    private static final int READ_TIMEOUT_MILLIS = 120_000;

    private final String backendId;
    private final String remoteHost;
    private final int remotePort;
    private final BiFunction<String, Integer, InetSocketAddress> addressResolver;
    private final SSLSocketFactory socketFactory;
    private final EnvelopeAuthenticator verifier;
    private final EnvelopeAuthenticator signer;
    private final EnvelopeCodec codec = new EnvelopeCodec();
    private final ChannelMessageHandler handler;
    private final Consumer<String> stateSink;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final AtomicBoolean running = new AtomicBoolean();
    private final Object lifecycleLock = new Object();
    private final Map<UUID, CompletableFuture<Boolean>> pending = new ConcurrentHashMap<>();
    private final AtomicReference<Socket> socket = new AtomicReference<>();
    private final AtomicReference<DataOutputStream> output = new AtomicReference<>();
    private final ScheduledExecutorService keepalives = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon(true).name("EnthusiaStaff-Channel-Keepalive").factory());
    private Thread connectionThread;

    public PersistentChannelClient(
            Configuration configuration,
            Clock clock,
            ChannelMessageHandler handler,
            Consumer<String> stateSink
    ) {
        this(configuration, clock, handler, stateSink, InetSocketAddress::new);
    }

    PersistentChannelClient(
            Configuration configuration,
            Clock clock,
            ChannelMessageHandler handler,
            Consumer<String> stateSink,
            BiFunction<String, Integer, InetSocketAddress> addressResolver
    ) {
        if (configuration == null || clock == null || handler == null || stateSink == null) {
            throw new IllegalArgumentException("persistent channel client configuration is invalid");
        }
        this.backendId = configuration.backendId();
        this.remoteHost = configuration.host();
        this.remotePort = configuration.port();
        this.addressResolver = Objects.requireNonNull(addressResolver, "addressResolver");
        this.socketFactory = configuration.tlsContext().getSocketFactory();
        this.clock = clock;
        this.handler = handler;
        this.stateSink = stateSink;
        this.signer = new EnvelopeAuthenticator(
                PROTOCOL_VERSION, clock, Duration.ofMinutes(2), Duration.ofSeconds(15),
                Map.of(configuration.backendId(), configuration.backendKey()),
                new ReplayGuard(1, Duration.ofMinutes(1))
        );
        this.verifier = new EnvelopeAuthenticator(
                PROTOCOL_VERSION, clock, Duration.ofMinutes(2), Duration.ofSeconds(15),
                Map.of(configuration.proxyId(), configuration.proxyKey()),
                new ReplayGuard(100_000, Duration.ofMinutes(3))
        );
    }

    public void start() {
        synchronized (lifecycleLock) {
            if (!running.compareAndSet(false, true)) {
                return;
            }
            connectionThread = new Thread(this::connectionLoop, "EnthusiaStaff-Channel-Client");
            connectionThread.setDaemon(true);
            connectionThread.start();
            keepalives.scheduleAtFixedRate(this::keepalive, 30, 30, TimeUnit.SECONDS);
        }
    }

    private void keepalive() {
        Socket current = socket.get(); // NOPMD - borrows the lifecycle-owned socket; disconnect owns closure.
        if (!running.get() || current == null || current.isClosed()) {
            return;
        }
        send(UUID.randomUUID(), "KEEPALIVE", "{}", Duration.ofSeconds(5)).thenAccept(acknowledged -> {
            if (!acknowledged) {
                try {
                    current.close();
                } catch (IOException ignored) {
                    // The reader owns disconnect and reconnect; never close a later connection.
                }
            }
        });
    }

    public boolean connected() {
        Socket current = socket.get();
        return current != null && current.isConnected() && !current.isClosed();
    }

    public CompletableFuture<Boolean> send(
            UUID messageId,
            String messageType,
            String payloadJson,
            Duration timeout
    ) {
        DataOutputStream current = output.get(); // NOPMD - borrows the stream owned by connectAndRead.
        if (current == null) {
            return CompletableFuture.completedFuture(false);
        }
        ProtocolEnvelope envelope = signer.sign(new UnsignedEnvelope(
                PROTOCOL_VERSION, messageId, backendId, messageType, clock.millis(), nonce(), payloadJson
        ));
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        pending.put(messageId, future);
        try {
            synchronized (current) {
                FrameTransport.write(current, codec, envelope);
            }
        } catch (IOException exception) {
            pending.remove(messageId);
            future.complete(false);
            disconnect();
        }
        return future.completeOnTimeout(false, timeout.toMillis(), TimeUnit.MILLISECONDS)
                .whenComplete((ignored, failure) -> pending.remove(messageId));
    }

    private void connectionLoop() {
        long backoffMillis = 1_000;
        while (running.get()) {
            try {
                connectAndRead();
                backoffMillis = 1_000;
            } catch (EOFException | SocketException ignored) {
                stateSink.accept("DISCONNECTED");
            } catch (IOException | RuntimeException exception) {
                stateSink.accept("CONNECTION_FAILED");
            } finally {
                disconnect();
            }
            if (!running.get()) {
                return;
            }
            try {
                Thread.sleep(backoffMillis);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            }
            backoffMillis = Math.min(backoffMillis * 2, 30_000);
        }
    }

    private void connectAndRead() throws IOException {
        SSLSocket opened = (SSLSocket) socketFactory.createSocket();
        try (opened) {
            configureTls(opened);
            // A proxy restart can replace the address behind its hostname.
            opened.connect(addressResolver.apply(remoteHost, remotePort), CONNECT_TIMEOUT_MILLIS);
            opened.setKeepAlive(true);
            opened.setTcpNoDelay(true);
            opened.setSoTimeout(HANDSHAKE_TIMEOUT_MILLIS);
            opened.startHandshake();
            opened.setSoTimeout(READ_TIMEOUT_MILLIS);
            try (DataOutputStream openedOutput =
                         new DataOutputStream(new BufferedOutputStream(opened.getOutputStream()));
                 DataInputStream input =
                         new DataInputStream(new BufferedInputStream(opened.getInputStream()))) {
                socket.set(opened);
                output.set(openedOutput);
                ProtocolEnvelope hello = signer.sign(new UnsignedEnvelope(
                        PROTOCOL_VERSION, UUID.randomUUID(), backendId, "HELLO", clock.millis(), nonce(), "{}"
                ));
                synchronized (openedOutput) {
                    FrameTransport.write(openedOutput, codec, hello);
                }
                stateSink.accept("CONNECTED");
                while (running.get()) {
                    ProtocolEnvelope envelope = FrameTransport.read(input, codec);
                    VerificationResult result = verifier.verify(envelope);
                    if (!result.accepted()) {
                        stateSink.accept("REJECTED_" + result.status());
                        continue;
                    }
                    if ("ACK".equals(envelope.messageType())) {
                        receiveAck(envelope.payloadJson());
                    } else if (handler.handle(envelope)) {
                        acknowledge(envelope.messageId());
                    }
                }
            }
        }
    }

    private void receiveAck(String payload) {
        try {
            UUID acknowledged = UUID.fromString(payload);
            CompletableFuture<Boolean> future = pending.remove(acknowledged);
            if (future != null) {
                future.complete(true);
            }
        } catch (IllegalArgumentException ignored) {
            stateSink.accept("MALFORMED_ACK");
        }
    }

    private void acknowledge(UUID messageId) throws IOException {
        DataOutputStream current = output.get(); // NOPMD - borrows the stream owned by connectAndRead.
        if (current == null) {
            throw new IOException("channel disconnected before acknowledgement");
        }
        ProtocolEnvelope acknowledgement = signer.sign(new UnsignedEnvelope(
                PROTOCOL_VERSION, UUID.randomUUID(), backendId, "ACK", clock.millis(), nonce(), messageId.toString()
        ));
        synchronized (current) {
            FrameTransport.write(current, codec, acknowledgement);
        }
    }

    private String nonce() {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        return java.util.HexFormat.of().formatHex(bytes);
    }

    private void disconnect() {
        output.set(null);
        Socket current = socket.getAndSet(null); // NOPMD - lifecycle handoff; this method closes the detached socket.
        if (current != null) {
            try {
                current.close();
            } catch (IOException ignored) {
                // Reconnect loop owns recovery.
            }
        }
        pending.values().forEach(future -> future.complete(false));
        pending.clear();
    }

    @Override
    public void close() {
        synchronized (lifecycleLock) {
            running.set(false);
            keepalives.shutdownNow();
            disconnect();
            if (connectionThread != null) {
                connectionThread.interrupt();
            }
        }
    }

    private static void configureTls(SSLSocket socket) {
        SSLParameters parameters = socket.getSSLParameters();
        parameters.setProtocols(new String[]{"TLSv1.3"});
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        socket.setSSLParameters(parameters);
    }
}
