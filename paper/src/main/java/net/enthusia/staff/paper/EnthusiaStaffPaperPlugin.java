package net.enthusia.staff.paper;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.enthusia.discord.platform.api.ManagedRolePlatform;
import net.enthusia.staff.authoritybridge.EmbeddedAuthorityBridge;
import net.enthusia.staff.authoritybridge.LegacyBridgeConfigMigration;
import net.enthusia.staff.moderation.api.PunishmentLifecyclePlatform;
import net.enthusia.staff.domain.OperationalMode;
import net.enthusia.staff.domain.auth.AuthorizationPolicy;
import net.enthusia.staff.domain.auth.StaffRank;
import net.enthusia.staff.domain.auth.DefaultAuthorizationPolicy;
import net.enthusia.staff.domain.ports.ModerationStore;
import net.enthusia.staff.domain.ports.AtomicReasonPolicyRepository;
import net.enthusia.staff.domain.ports.OperationalStateStore;
import net.enthusia.staff.domain.runtime.OperationalStateSnapshot;
import net.enthusia.staff.paper.aireview.AiReviewSubsystem;
import net.enthusia.staff.paper.alert.PunishmentRequestAlertController;
import net.enthusia.staff.paper.alert.PunishmentRequestAlertLifecycle;
import net.enthusia.staff.paper.alert.PunishmentRequestAlertWorkerSettings;
import net.enthusia.staff.paper.auth.PaperStaffRankResolver;
import net.enthusia.staff.paper.client.ClientEvidenceCollector;
import net.enthusia.staff.paper.commandbridge.PaperCommandBridgeConfiguration;
import net.enthusia.staff.paper.commandbridge.PaperCommandBridgeRuntime;
import net.enthusia.staff.paper.config.PaperConfigurationLoader;
import net.enthusia.staff.paper.config.ModerationFeatureSettings;
import net.enthusia.staff.paper.config.PaperConfigurationSnapshot;
import net.enthusia.staff.paper.config.PaperConfigurationValidationException;
import net.enthusia.staff.paper.config.ReasonPolicyConfigurationLoader;
import net.enthusia.staff.paper.config.RestartRequiredConfiguration;
import net.enthusia.staff.paper.config.reload.ConfigurationReloadAction;
import net.enthusia.staff.paper.config.reload.ConfigurationReloadCoordinator;
import net.enthusia.staff.paper.config.reload.ConfigurationReloadResult;
import net.enthusia.staff.paper.discordplatform.PaperManagedRolePlatform;
import net.enthusia.staff.paper.moderationplatform.PaperPunishmentLifecyclePlatform;
import net.enthusia.staff.paper.enforcement.MuteEnforcementListener;
import net.enthusia.staff.paper.integration.PolarSpectatorPhaseCompatibility;
import net.enthusia.staff.paper.punishment.policyv2.PolicyV2ShadowRuntime;
import net.enthusia.staff.paper.report.ChatContextBuffer;
import net.enthusia.staff.persistence.DatabaseConfig;
import net.enthusia.staff.persistence.JdbcPolicyV1BehavioralHistorySource;
import net.enthusia.staff.persistence.JdbcPolicyV2EnforcementStore;
import net.enthusia.staff.persistence.JdbcPolicyV2Store;
import net.enthusia.staff.persistence.MariaDb;
import net.enthusia.staff.persistence.MariaDbRuntime;
import net.enthusia.staff.protocol.PersistentChannelClient;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

public final class EnthusiaStaffPaperPlugin extends JavaPlugin {
    private final AuthorizationPolicy authorizationPolicy = new DefaultAuthorizationPolicy();
    private final RuntimeHealth health = new RuntimeHealth();
    private final AtomicReference<OperationalMode> mode = new AtomicReference<>(OperationalMode.BOOTSTRAP);
    private final ConcurrentHashMap<String, String> featureIssues = new ConcurrentHashMap<>();
    private final AtomicReference<Map<String, String>> operationalIssues = new AtomicReference<>(
            Map.of("bootstrap", "Initialization has not completed")
    );
    private final PaperRuntimeLifecycle<PaperStorageBindings, ScheduledTask, PersistentChannelClient> lifecycle =
            new PaperRuntimeLifecycle<>();

    private ExecutorService workers;
    private AiReviewSubsystem aiReview;
    private AtomicReasonPolicyRepository reasonPolicies;
    private MuteEnforcementListener muteEnforcement;
    private final AtomicBoolean channelConnected = new AtomicBoolean();
    private final ObjectMapper json = new ObjectMapper();
    private ChatContextBuffer chatContext;
    private PaperRuntimeComponents runtimeComponents;
    private PaperIntegrationManager integrations;
    private ClientEvidenceCollector clientEvidenceCollector;
    private PaperResourceCloser resources;
    private PaperConfigurationLoader configurationLoader;
    private PaperConfigurationSnapshot configurationSnapshot;
    private PunishmentRequestAlertController alertController;
    private ConfigurationReloadCoordinator reloadCoordinator;
    private PolicyV2ShadowRuntime policyV2Runtime;
    private PaperDatabaseConfiguration.Settings databaseSettings;
    private PaperOperationalTaskCoordinator operationalTasks;
    private PaperCommandBridgeRuntime commandBridge;
    private EmbeddedAuthorityBridge embeddedAuthorityBridge;
    private Optional<PaperManagedRolePlatform> managedRolePlatform = Optional.empty();
    private Optional<PaperPunishmentLifecyclePlatform> punishmentLifecyclePlatform = Optional.empty();

    @Override
    public void onLoad() {
        PolarSpectatorPhaseCompatibility.prepareOnLoad(this, featureIssues);
    }

    @Override
    public void onEnable() {
        resources = new PaperResourceCloser(getLogger());
        saveDefaultConfig();
        configurationLoader = new PaperConfigurationLoader();
        try {
            configurationSnapshot = configurationLoader.load(configurationFile(), dataDirectory());
        } catch (PaperConfigurationValidationException exception) {
            publishStartupConfigurationFailure(exception);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        databaseSettings = PaperDatabaseConfiguration.snapshot(getConfig());
        startEmbeddedAuthority();
        if (Files.notExists(reasonPolicyFile())) {
            saveResource("reason-policies.yml", false);
        }
        Path policyV2File = dataDirectory().resolve("policy-v2.yml");
        if (Files.notExists(policyV2File)) {
            saveResource("policy-v2.yml", false);
        }
        boolean policiesReady = loadReasonPolicies();
        RestartRequiredConfiguration bootstrap = configurationSnapshot.restartRequired();
        workers = BoundedExecutorFactory.create(bootstrap.workerThreads(), bootstrap.workerQueueCapacity());
        initializeAlertController();
        if (policiesReady) {
            reloadCoordinator = new ConfigurationReloadCoordinator(
                    configurationSnapshot,
                    () -> configurationLoader.load(configurationFile(), dataDirectory()),
                    () -> new ReasonPolicyConfigurationLoader().load(reasonPolicyFile()),
                    reasonPolicies,
                    alertController,
                    this::logRejectedConfiguration,
                    this::publishReloadIssue
            );
        }
        runtimeComponents = createRuntimeComponents();
        operationalTasks = new PaperOperationalTaskCoordinator(
                workers,
                lifecycle::stopping,
                this::refreshOperationalState,
                runtimeComponents.reportEvidenceMaintenance(),
                () -> storageValue(PaperStorageBindings::punishmentRequestStore),
                this::activeAlertSettings,
                Clock.systemUTC(),
                getLogger()
        );
        integrations = createIntegrationManager();
        integrations.initializeEconomy();
        clientEvidenceCollector = ClientEvidenceCollector.discover(this, Clock.systemUTC());
        integrations.initializeModerationProviders();
        aiReview = AiReviewSubsystem.create(
                this,
                json,
                System::getenv,
                runtimeComponents.staffMode()::authorityActive,
                runtimeComponents.staffMode()::activeSessionId,
                runtimeComponents.staffMode()::sessionRank
        );
        aiReview.start();
        if (!runtimeComponents.staffMode().combat().availableWhenRequired()) {
            featureIssues.put("combatlogx", "CombatLogX is present but its combat-query API is unavailable");
        }
        if (policiesReady) {
            chatContext = new ChatContextBuffer(Clock.systemUTC());
            getServer().getPluginManager().registerEvents(chatContext, this);
            integrations.initializeAutomod();
        }
        if (policiesReady) {
            initializePolicyV2Runtime();
            registerCommands();
        } else {
            PaperCommandRegistrar.registerStatus(this, health, reloadAction());
        }
        runtimeComponents.registerServices(this);
        registerManagedRolePlatform();
        registerPunishmentLifecyclePlatform();
        if (policiesReady) {
            muteEnforcement = new MuteEnforcementListener(
                    this,
                    Clock.systemUTC(),
                    networkServerId(),
                    mode::get,
                    () -> storageValue(PaperStorageBindings::sanctionLookup),
                    () -> storageValue(PaperStorageBindings::playerDirectory),
                    workers,
                    () -> storageValue(PaperStorageBindings::altMuteEvasionAlertStore)
            );
            getServer().getPluginManager().registerEvents(muteEnforcement, this);
            muteEnforcement.start();
            integrations.initializeRoseChat();
            startStorageBootstrap();
        }
    }

    @Override
    public void onDisable() {
        new PaperShutdownCoordinator(
                this::stopOperationalRuntime,
                this::closeNonDatabaseResources,
                this::shutdownWorkers,
                this::markStaffSessionsForRecovery,
                this::closeDatabaseRuntime
        ).shutdown();
    }

    private void closeNonDatabaseResources() {
        PolarSpectatorPhaseCompatibility.close(this);
        unregisterPunishmentLifecyclePlatform();
        unregisterManagedRolePlatform();
        resources.close("player activity tracker", getServer().getServicesManager().load(
                net.enthusia.staff.paper.staff.PlayerActivityListener.class));
        resources.close("investigation join alerts", getServer().getServicesManager().load(
                net.enthusia.staff.paper.staff.InvestigationJoinListener.class));
        if (integrations != null) {
            integrations.closeChatBridge();
        }
        resources.close("AI review subsystem", aiReview);
        resources.close("mute enforcement", muteEnforcement);
        resources.close("armadillo protection", runtimeComponents == null ? null : runtimeComponents.armadilloProtection());
        resources.close("inventory coordinator", runtimeComponents == null ? null : runtimeComponents.inventory());
        resources.close("staff action audit logger",
                runtimeComponents == null ? null : runtimeComponents.staffActionLogger());
        if (integrations != null) {
            integrations.closeEconomyResources();
        }
    }

    public OperationalMode operationalMode() {
        return mode.get();
    }

    public ModerationStore moderationStore() {
        return storageValue(PaperStorageBindings::moderationStore);
    }

    public ExecutorService workers() {
        return workers;
    }

    private void initializeAlertController() {
        String owner = "paper:" + networkServerId() + ":" + UUID.randomUUID();
        alertController = new PunishmentRequestAlertController(
                owner,
                configurationSnapshot.punishmentRequestAlerts(),
                (leaseOwner, settings, storage) -> new PunishmentRequestAlertLifecycle(
                        this,
                        Clock.systemUTC(),
                        leaseOwner,
                        settings,
                        storage.alerts(),
                        storage.requests(),
                        storage.players(),
                        workers,
                        lifecycle::stopping
                ),
                this::publishAlertStatus
        );
    }

    private void registerManagedRolePlatform() {
        PaperManagedRolePlatform current = new PaperManagedRolePlatform(
                () -> storageValue(bindings -> bindings.runtime().dataSource()),
                workers,
                json,
                Clock.systemUTC()
        );
        managedRolePlatform = Optional.of(current);
        getServer().getServicesManager().register(
                ManagedRolePlatform.class,
                current,
                this,
                ServicePriority.Normal
        );
    }

    private void unregisterManagedRolePlatform() {
        managedRolePlatform.ifPresent(current ->
                getServer().getServicesManager().unregister(ManagedRolePlatform.class, current));
        managedRolePlatform = Optional.empty();
    }

    private void registerPunishmentLifecyclePlatform() {
        PaperPunishmentLifecyclePlatform current = new PaperPunishmentLifecyclePlatform(
                () -> storageValue(bindings -> bindings.runtime().dataSource()),
                workers,
                Clock.systemUTC()
        );
        punishmentLifecyclePlatform = Optional.of(current);
        getServer().getServicesManager().register(
                PunishmentLifecyclePlatform.class,
                current,
                this,
                ServicePriority.Normal
        );
    }

    private void unregisterPunishmentLifecyclePlatform() {
        punishmentLifecyclePlatform.ifPresent(current ->
                getServer().getServicesManager().unregister(PunishmentLifecyclePlatform.class, current));
        punishmentLifecyclePlatform = Optional.empty();
    }

    private Path dataDirectory() {
        return getDataFolder().toPath().toAbsolutePath().normalize();
    }

    private Path configurationFile() {
        return dataDirectory().resolve("config.yml");
    }

    private Path reasonPolicyFile() {
        return dataDirectory().resolve("reason-policies.yml");
    }

    private void publishStartupConfigurationFailure(PaperConfigurationValidationException exception) {
        featureIssues.put("configuration", "Startup configuration validation failed");
        health.update(OperationalMode.DEGRADED, Map.copyOf(featureIssues));
        getLogger().severe("EnthusiaStaff configuration is invalid; the plugin will be disabled");
        for (String error : exception.errors()) {
            getLogger().severe("Configuration error: " + error);
        }
    }

    private ModerationFeatureSettings activeModerationFeatures() {
        ConfigurationReloadCoordinator coordinator = reloadCoordinator;
        return coordinator == null
                ? configurationSnapshot.moderationFeatures()
                : coordinator.activeSnapshot().moderationFeatures();
    }

    private ConfigurationReloadAction reloadAction() {
        ConfigurationReloadCoordinator coordinator = reloadCoordinator;
        if (coordinator != null) {
            return coordinator;
        }
        return () -> new ConfigurationReloadResult(
                ConfigurationReloadResult.Outcome.APPLY_FAILED,
                "Reload is unavailable because initial reason-policy validation did not succeed",
                List.of("Correct reason-policies.yml and perform a full server restart"),
                false
        );
    }

    private void logRejectedConfiguration(List<String> details) {
        getLogger().warning("EnthusiaStaff configuration reload was rejected");
        for (String detail : details) {
            getLogger().warning("Reload detail: " + detail);
        }
    }

    private void publishReloadIssue(String issue) {
        if (issue == null || issue.isBlank()) {
            featureIssues.remove("configuration-reload");
        } else {
            featureIssues.put("configuration-reload", issue);
        }
        refreshHealth(mode.get());
    }

    private void publishAlertStatus(PunishmentRequestAlertController.Status status) {
        if (status.state() == PunishmentRequestAlertController.State.ACTIVE
                || status.state() == PunishmentRequestAlertController.State.CLOSED) {
            featureIssues.remove("punishment-request-alerts");
        } else {
            featureIssues.put("punishment-request-alerts", status.issue());
        }
        refreshHealth(mode.get());
    }

    private void startStorageBootstrap() {
        StorageBootstrapCoordinator<StorageBootstrapContext> storageBootstrap =
                new StorageBootstrapCoordinator<>(
                this::submitWorker,
                this::scheduleGlobal,
                this::scheduleBootstrapRetry,
                new StorageBootstrapCoordinator.StoragePhase<>() {
                    @Override
                    public StorageBootstrapContext openAndPublish() {
                        return openStoragePhase();
                    }

                    @Override
                    public boolean isPublished(StorageBootstrapContext context) {
                        return lifecycle.storage()
                                .filter(current -> current == context.bindings())
                                .isPresent();
                    }

                    @Override
                    public void removeAndClose(StorageBootstrapContext context) {
                        lifecycle.removeStorageIf(current -> current == context.bindings())
                                .ifPresent(bindings -> resources.close("MariaDB runtime", bindings.runtime()));
                    }

                    @Override
                    public void failed(RuntimeException failure) {
                        if (!lifecycle.stopping()) {
                            setDegraded("mariadb",
                                    "Connection, schema, or startup recovery failed after bounded retries; "
                                            + "see the sanitized console error");
                        }
                    }

                    @Override
                    public void retrying(
                            int nextAttempt,
                            int maximumAttempts,
                            long delayMillis,
                            RuntimeException failure
                    ) {
                        lifecycle.runIfRunning(() -> {
                            mode.set(OperationalMode.BOOTSTRAP);
                            publishHealth(OperationalMode.BOOTSTRAP, Map.of(
                                    "mariadb-retrying",
                                    "Storage startup attempt " + nextAttempt + " of " + maximumAttempts
                                            + " is scheduled after " + delayMillis + " ms"
                            ));
                        });
                    }

                    @Override
                    public void recovered(int attemptCount) {
                        if (attemptCount > 1 && getLogger().isLoggable(Level.INFO)) {
                            getLogger().info("MariaDB startup recovered on bounded attempt " + attemptCount);
                        }
                    }
                },
                new StorageBootstrapCoordinator.BukkitRecovery<>() {
                    @Override
                    public List<UUID> onlinePlayerIds() {
                        return getServer().getOnlinePlayers().stream()
                                .map(Player::getUniqueId)
                                .toList();
                    }

                    @Override
                    public void capturePlayer(
                            UUID playerId,
                            java.util.function.Consumer<StorageBootstrapCoordinator.PlayerSnapshot> captured,
                            Runnable retired
                    ) {
                        captureStartupPlayer(playerId, captured, retired);
                    }

                    @Override
                    public void verifyFreeze(StorageBootstrapCoordinator.PlayerSnapshot snapshot) {
                        runtimeComponents.freeze().verify(snapshot.playerId(), snapshot.playerName());
                    }

                    @Override
                    public void recoverStaffMode(StorageBootstrapCoordinator.PlayerSnapshot snapshot) {
                        runtimeComponents.staffMode().recover(snapshot.playerId(), snapshot.rank());
                    }

                    @Override
                    public void initializeVanish() {
                        runtimeComponents.vanish().initialize();
                    }

                    @Override
                    public void attachAlerts(StorageBootstrapContext context) {
                        attachPunishmentRequestAlerts(context.bindings());
                    }

                    @Override
                    public void detachAlerts() {
                        if (alertController != null) {
                            alertController.detachStorage();
                        }
                    }

                    @Override
                    public void publishOperationalState(StorageBootstrapContext context) {
                        publishBootstrapPromotion(context.promotion());
                    }
                },
                new StorageBootstrapCoordinator.FollowUp<>() {
                    @Override
                    public void run(StorageBootstrapContext context) {
                        finishStorageFollowUp(context.bindings());
                    }

                    @Override
                    public void failed(RuntimeException failure) {
                        setDegraded("bootstrap-follow-up",
                                "Storage is available but asynchronous runtime startup did not complete");
                    }
                },
                lifecycle::stopping,
                getLogger()
        );
        if (!storageBootstrap.start() && storageBootstrap.retryScheduled()) {
            publishHealth(OperationalMode.BOOTSTRAP, Map.of(
                    "mariadb-retrying",
                    "The initial bounded-worker submission was rejected; storage retry scheduling is in progress"
            ));
        }
    }

    private StorageBootstrapContext openStoragePhase() {
        if (lifecycle.stopping()) {
            return null;
        }
        Optional<DatabaseConfig> database = new PaperDatabaseConfiguration(
                databaseSettings, System::getenv).load();
        if (database.isEmpty()) {
            degradeBootstrap(
                    "Required database environment variables are missing; destructive actions are disabled");
            return null;
        }
        MariaDbRuntime opened = null;
        boolean published = false;
        try {
            opened = MariaDb.initializePaper(database.orElseThrow());
            PaperStorageBindings bindings = PaperStorageBindings.create(
                    opened, authorizationPolicy, reasonPolicies);
            BootstrapPromotion promotion = resolveBootstrapPromotion(opened);
            if (lifecycle.stopping() || !lifecycle.publishStorage(bindings)) {
                resources.close("MariaDB runtime opened during shutdown", opened);
                return null;
            }
            published = true;
            return new StorageBootstrapContext(bindings, promotion);
        } catch (RuntimeException exception) {
            if (opened != null && !published) {
                resources.close("partially initialized MariaDB runtime", opened);
            }
            throw exception;
        }
    }

    private void captureStartupPlayer(
            UUID playerId,
            java.util.function.Consumer<StorageBootstrapCoordinator.PlayerSnapshot> captured,
            Runnable retired
    ) {
        Player located = getServer().getPlayer(playerId);
        if (located == null) {
            retired.run();
            return;
        }
        boolean scheduled = located.getScheduler().execute(
                this,
                () -> {
                    Player current = getServer().getPlayer(playerId);
                    if (current == null || !current.isOnline()) {
                        retired.run();
                        return;
                    }
                    StaffRank rank = PaperStaffRankResolver.resolve(current::hasPermission).orElse(null);
                    captured.accept(new StorageBootstrapCoordinator.PlayerSnapshot(
                            playerId, current.getName(), rank));
                },
                retired,
                1L
        );
        if (!scheduled) {
            retired.run();
        }
    }

    private void attachPunishmentRequestAlerts(PaperStorageBindings bindings) {
        if (alertController == null || lifecycle.stopping()) {
            throw new IllegalStateException("alert controller is unavailable during storage publication");
        }
        PunishmentRequestAlertController.ApplyResult result = alertController.attachStorage(
                new PunishmentRequestAlertController.Storage(
                        bindings.punishmentRequestAlertStore(),
                        bindings.punishmentRequestStore(),
                        bindings.playerDirectory()
                )
        );
        if (result.outcome() == PunishmentRequestAlertController.Outcome.UNAVAILABLE
                || result.outcome() == PunishmentRequestAlertController.Outcome.SHUTTING_DOWN) {
            RuntimeException failure = result.failure() == null
                    ? new IllegalStateException(result.message())
                    : result.failure();
            throw failure;
        }
    }

    private void publishBootstrapPromotion(BootstrapPromotion promotion) {
        if (lifecycle.stopping()) {
            return;
        }
        if (promotion.mode().isPresent()) {
            OperationalMode next = promotion.mode().orElseThrow();
            publishBootstrapMode(next, promotion.issues());
        } else if (!promotion.issues().isEmpty()) {
            Map.Entry<String, String> issue = promotion.issues().entrySet().iterator().next();
            setDegraded(issue.getKey(), issue.getValue());
        }
    }

    private void startEmbeddedAuthority() {
        try {
            LegacyBridgeConfigMigration.Result result = LegacyBridgeConfigMigration.migrate(dataDirectory());
            if (result.copied() > 0) {
                getLogger().log(Level.INFO,
                        "legacy_bridge_configuration_imported files={0} source_preserved=true features_default_off=true",
                        result.copied());
            }
            embeddedAuthorityBridge = EmbeddedAuthorityBridge.open(this, dataDirectory());
        } catch (RuntimeException exception) {
            featureIssues.put("embedded-authority", "Private authority service unavailable; feature disabled");
            getLogger().log(Level.WARNING,
                    "embedded_authority_start_failed type={0}", exception.getClass().getSimpleName());
        }
    }

    private void startEmbeddedCollector(MariaDbRuntime storage) {
        if (embeddedAuthorityBridge == null || lifecycle.stopping()) {
            return;
        }
        boolean scheduled = scheduleGlobal(() -> {
            if (lifecycle.stopping()) {
                return;
            }
            try {
                DatabaseConfig primary = new PaperDatabaseConfiguration(
                        databaseSettings, System::getenv).load().orElseThrow();
                embeddedAuthorityBridge.startCollector(storage.dataSource(), networkServerId(), primary);
            } catch (RuntimeException exception) {
                featureIssues.put("embedded-collector", "Transition collection unavailable; feature disabled");
                getLogger().log(Level.WARNING,
                        "embedded_collector_start_failed type={0}", exception.getClass().getSimpleName());
            }
        });
        if (!scheduled) {
            featureIssues.put("embedded-collector", "Collector startup could not be scheduled");
        }
    }

    private void finishStorageFollowUp(PaperStorageBindings bindings) {
        if (lifecycle.stopping()
                || lifecycle.storage().filter(current -> current == bindings).isEmpty()) {
            return;
        }
        try {
            startChannelClient(bindings.runtime());
        } catch (RuntimeException exception) {
            channelConnected.set(false);
            getLogger().log(Level.SEVERE,
                    "Persistent Velocity channel initialization failed; new punishment writes are disabled",
                    exception);
        }
        startCommandBridge(bindings.runtime());
        startEmbeddedCollector(bindings.runtime());
        if (!lifecycle.stopping()) {
            registerOperationalStateTask();
        }
    }

    private void startCommandBridge(MariaDbRuntime storage) {
        if (commandBridge != null || lifecycle.stopping()) {
            return;
        }
        try {
            Optional<PaperCommandBridgeConfiguration> configured =
                    PaperCommandBridgeConfiguration.fromEnvironment(System.getenv());
            if (configured.isEmpty()) {
                featureIssues.remove("discord-command-bridge");
                return;
            }
            commandBridge = PaperCommandBridgeRuntime.open(
                    this, networkServerId(), storage, configured.orElseThrow(),
                    runtimeComponents.staffMode()::authorityActive);
            featureIssues.remove("discord-command-bridge");
        } catch (RuntimeException exception) {
            featureIssues.put(
                    "discord-command-bridge",
                    "Authenticated Discord console endpoint is unavailable; no remote commands are accepted");
            getLogger().log(Level.WARNING,
                    "discord_command_bridge_start_failed type={0}",
                    exception.getClass().getSimpleName());
        }
        refreshHealth(mode.get());
    }

    private boolean submitWorker(Runnable operation) {
        if (workers == null || workers.isShutdown()) {
            return false;
        }
        try {
            workers.execute(operation);
            return true;
        } catch (RejectedExecutionException exception) {
            return false;
        }
    }

    private boolean scheduleGlobal(Runnable operation) {
        if (lifecycle.stopping()) {
            return false;
        }
        try {
            getServer().getGlobalRegionScheduler().execute(this, operation);
            return true;
        } catch (RuntimeException exception) {
            getLogger().log(Level.WARNING, "Global bootstrap scheduling failed", exception);
            return false;
        }
    }

    private boolean scheduleBootstrapRetry(Runnable operation, long delayMillis) {
        if (lifecycle.stopping()) {
            return false;
        }
        try {
            getServer().getAsyncScheduler().runDelayed(
                    this,
                    ignored -> operation.run(),
                    Math.max(1L, delayMillis),
                    TimeUnit.MILLISECONDS
            );
            return true;
        } catch (RuntimeException exception) {
            getLogger().log(Level.WARNING, "Bootstrap retry scheduling failed", exception);
            return false;
        }
    }

    private void registerOperationalStateTask() {
        ScheduledTask task = getServer().getAsyncScheduler().runAtFixedRate(
                this,
                ignored -> runOperationalTasks(),
                5,
                5,
                TimeUnit.SECONDS
        );
        if (!lifecycle.publishTask(task)) {
            cancelTask(task);
        }
    }

    private void runOperationalTasks() {
        PaperOperationalTaskCoordinator current = operationalTasks;
        if (current != null) {
            current.trigger();
        }
    }

    private PunishmentRequestAlertWorkerSettings activeAlertSettings() {
        ConfigurationReloadCoordinator current = reloadCoordinator;
        return current == null
                ? configurationSnapshot.punishmentRequestAlerts()
                : current.activeSnapshot().punishmentRequestAlerts();
    }

    private void degradeBootstrap(String reason) {
        if (!lifecycle.stopping()) {
            setDegraded("mariadb", reason);
        }
    }

    private void stopOperationalRuntime() {
        lifecycle.beginShutdown(() -> {
            mode.set(OperationalMode.MAINTENANCE);
            publishHealth(OperationalMode.MAINTENANCE, Map.of("shutdown", "Runtime is shutting down"));
        });
        resources.close("operational task coordinator", operationalTasks);
        resources.close("punishment-request alert controller", alertController);
        resources.close("Discord command bridge", commandBridge);
        resources.close("embedded authority bridge", embeddedAuthorityBridge);
        cancelOperationalStateTask();
        closeChannelClient();
    }

    private void cancelOperationalStateTask() {
        lifecycle.removeTask().ifPresent(this::cancelTask);
    }

    private void cancelTask(ScheduledTask task) {
        try {
            task.cancel();
        } catch (RuntimeException exception) {
            getLogger().log(Level.WARNING, "Operational-state task cleanup failed", exception);
        }
    }

    private void closeChannelClient() {
        channelConnected.set(false);
        lifecycle.removeChannel().ifPresent(client -> {
            if (integrations != null) {
                integrations.unbindChatChannel(client);
            }
            resources.close("persistent Velocity channel", client);
        });
    }

    private void shutdownWorkers() {
        if (workers == null) {
            return;
        }
        try {
            workers.shutdown();
            if (!workers.awaitTermination(5, TimeUnit.SECONDS)) {
                workers.shutdownNow();
                if (!workers.awaitTermination(5, TimeUnit.SECONDS)) {
                    getLogger().warning("Worker tasks did not terminate within the shutdown deadline");
                }
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            workers.shutdownNow();
        } catch (RuntimeException exception) {
            try {
                workers.shutdownNow();
            } catch (RuntimeException forcedFailure) {
                exception.addSuppressed(forcedFailure);
            }
            getLogger().log(Level.WARNING, "Worker executor cleanup failed", exception);
        }
    }

    private void markStaffSessionsForRecovery() {
        var sessions = storageValue(PaperStorageBindings::staffSessionStore);
        if (sessions == null) {
            return;
        }
        int marked = sessions.recoveryRequiredForServer(
                networkServerId(),
                "Paper runtime disabled before normal staff-mode exit",
                Clock.systemUTC().instant()
        );
        if (marked > 0 && getLogger().isLoggable(Level.INFO)) {
            getLogger().info("Marked " + marked
                    + " in-progress Staff Mode exit(s) for exact restoration after restart");
        }
    }

    private void closeDatabaseRuntime() {
        Optional<PaperStorageBindings> current = lifecycle.removeStorage();
        current.ifPresent(bindings -> resources.close("MariaDB runtime", bindings.runtime()));
    }

    private <T> T storageValue(Function<PaperStorageBindings, T> selector) {
        return lifecycle.storageValue(selector);
    }

    private void refreshOperationalState() {
        Optional<PaperStorageBindings> current = lifecycle.storage();
        if (current.isEmpty() || lifecycle.stopping()) {
            return;
        }
        MariaDbRuntime runtime = current.orElseThrow().runtime();
        try {
            OperationalStateSnapshot state = runtime.operationalStateStore().current();
            if (!acceptOperationalState(runtime.operationalStateStore(), state)) {
                return;
            }
            OperationalMode previous = mode.getAndSet(state.mode());
            logModeChange(previous, state.mode());
            publishHealth(state.mode(), operationalIssues(state.mode()));
        } catch (RuntimeException exception) {
            handleOperationalStateFailure();
            getLogger().log(Level.SEVERE, "Operational state refresh failed", exception);
        }
    }

    private boolean acceptOperationalState(OperationalStateStore states, OperationalStateSnapshot state) {
        if (state.mode() != OperationalMode.ACTIVE || states.hasAuthorizedCutover()) {
            return true;
        }
        setDegraded("cutover", "ACTIVE has no authorized cutover record; enforcement remains blocked");
        return false;
    }

    private void logModeChange(OperationalMode previous, OperationalMode current) {
        if (previous != current && getLogger().isLoggable(Level.INFO)) {
            getLogger().info("Operational mode changed from " + previous + " to " + current);
        }
    }

    private Map<String, String> operationalIssues(OperationalMode current) {
        if (current != OperationalMode.ACTIVE) {
            return Map.of("mode", "Sensitive actions are disabled in " + current);
        }
        if (channelConnected.get()) {
            return Map.of();
        }
        return Map.of("channel", "Persistent Velocity connection is unavailable; new punishments are disabled");
    }

    private void handleOperationalStateFailure() {
        if (mode.get() == OperationalMode.ACTIVE) {
            publishHealth(OperationalMode.DEGRADED, Map.of(
                    "operational-state", "State refresh failed; cached active-sanction enforcement remains fail-closed"
            ));
            return;
        }
        setDegraded("operational-state", "Operational state refresh failed; enforcement is disabled");
    }

    private BootstrapPromotion resolveBootstrapPromotion(MariaDbRuntime runtime) {
        OperationalStateStore states = runtime.operationalStateStore();
        OperationalStateSnapshot persisted = states.current();
        if (persisted.mode() == OperationalMode.ACTIVE && !states.hasAuthorizedCutover()) {
            return new BootstrapPromotion(Optional.empty(), Map.of(
                    "cutover",
                    "Persistent ACTIVE state has no authorized cutover record; enforcement is blocked"
            ));
        }
        if (persisted.mode() != OperationalMode.BOOTSTRAP) {
            OperationalMode next = persisted.mode();
            return new BootstrapPromotion(Optional.of(next), bootstrapIssues(next));
        }
        boolean transitioned = states.transition(
                persisted.revision(),
                OperationalMode.SHADOW_MIGRATION,
                null,
                "Schema initialized; LiteBans remains authoritative during shadow migration",
                Clock.systemUTC().instant()
        );
        if (!transitioned) {
            return new BootstrapPromotion(Optional.empty(), Map.of(
                    "operational-state",
                    "Concurrent bootstrap transition detected; retry after state review"
            ));
        }
        return new BootstrapPromotion(
                Optional.of(OperationalMode.SHADOW_MIGRATION),
                bootstrapIssues(OperationalMode.SHADOW_MIGRATION)
        );
    }

    private Map<String, String> bootstrapIssues(OperationalMode next) {
        return switch (next) {
            case ACTIVE -> Map.of();
            case SHADOW_MIGRATION -> Map.of(
                    "authority", "LiteBans remains authoritative; EnthusiaStaff enforcement is disabled");
            case MAINTENANCE -> Map.of("maintenance", "Maintenance mode blocks sensitive state changes");
            default -> Map.of("mode", "Sensitive actions are disabled in " + next);
        };
    }

    private void publishBootstrapMode(OperationalMode next, Map<String, String> issues) {
        lifecycle.runIfRunning(() -> {
            mode.set(next);
            publishHealth(next, issues);
            if (getLogger().isLoggable(Level.INFO)) {
                getLogger().info("Storage verified; EnthusiaStaff entered " + next);
            }
        });
    }

    private void setDegraded(String component, String reason) {
        lifecycle.runIfRunning(() -> {
            mode.set(OperationalMode.DEGRADED);
            publishHealth(OperationalMode.DEGRADED, Map.of(component, reason));
            getLogger().warning(reason);
        });
    }

    private void publishHealth(OperationalMode currentMode, Map<String, String> dynamicIssues) {
        operationalIssues.set(Map.copyOf(dynamicIssues));
        refreshHealth(currentMode);
    }

    private void refreshHealth(OperationalMode currentMode) {
        Map<String, String> combined = new java.util.LinkedHashMap<>(featureIssues);
        combined.putAll(operationalIssues.get());
        health.update(currentMode, combined);
    }

    private void registerCommands() {
        PaperCommandRegistrar.registerStatus(this, health, reloadAction());
        new PaperCommandRegistrar(new PaperCommandRegistrar.Dependencies(
                new PaperCommandRegistrar.Environment(
                        this, Clock.systemUTC(), networkServerId(), workers, this::activeModerationFeatures
                ),
                new PaperCommandRegistrar.Policy(mode::get, this::effectiveWriteMode, authorizationPolicy, reasonPolicies),
                lifecycle::storage,
                new PaperCommandRegistrar.PlayerComponents(
                        runtimeComponents.freeze(),
                        runtimeComponents.freezeNotices(),
                        runtimeComponents.staffMode(),
                        runtimeComponents.vanish(),
                        runtimeComponents.inventory()
                ),
                new PaperCommandRegistrar.IntegrationSuppliers(
                        integrations::economy,
                        integrations::confiscation,
                        integrations::roseChat,
                        integrations::market,
                        integrations::reputation
                ),
                new PaperCommandRegistrar.EvidenceComponents(chatContext, clientEvidenceCollector),
                policyV2Runtime
        )).register();
    }

    private void initializePolicyV2Runtime() {
        policyV2Runtime = new PolicyV2ShadowRuntime(
                this,
                Clock.systemUTC(),
                getDataFolder().toPath().resolve("policy-v2.yml"),
                new PolicyV2ShadowRuntime.StoreSuppliers(
                        () -> storageValue(bindings -> new JdbcPolicyV2Store(bindings.runtime().dataSource())),
                        () -> storageValue(bindings -> new JdbcPolicyV2EnforcementStore(bindings.runtime().dataSource())),
                        () -> storageValue(PaperStorageBindings::playerDirectory),
                        () -> storageValue(bindings ->
                                new JdbcPolicyV1BehavioralHistorySource(bindings.runtime().dataSource()))
                ),
                new PolicyV2ShadowRuntime.RuntimeServices(
                        new net.enthusia.staff.paper.auth.ActiveDutyAuthorizationPolicy(
                                authorizationPolicy,
                                runtimeComponents.staffMode()::authorityActive,
                                net.enthusia.staff.paper.auth.ActiveDutyAuthorizationPolicy
                                        .punishOffDutyPermission(getServer())
                        ),
                        workers,
                        issue -> {
                            if (issue.isPresent()) {
                                featureIssues.put("policy-v2", issue.orElseThrow());
                            } else {
                                featureIssues.remove("policy-v2");
                            }
                            refreshHealth(mode.get());
                        }
                )
        );
    }

    private PaperRuntimeComponents createRuntimeComponents() {
        return PaperRuntimeComponents.create(new PaperRuntimeComponents.Dependencies(
                new PaperRuntimeComponents.Environment(
                        this, Clock.systemUTC(), networkServerId(), inventoryScopeId(), workers
                ),
                new PaperRuntimeComponents.Policy(this::effectiveWriteMode),
                new PaperRuntimeComponents.Stores(
                        () -> storageValue(PaperStorageBindings::reportStore),
                        () -> storageValue(PaperStorageBindings::freezeStore),
                        () -> storageValue(PaperStorageBindings::staffSessionStore),
                        () -> storageValue(PaperStorageBindings::staffPreferenceStore),
                        () -> storageValue(PaperStorageBindings::vanishStore),
                        () -> storageValue(PaperStorageBindings::inventoryJournalStore),
                        () -> storageValue(PaperStorageBindings::playerDirectory),
                        () -> storageValue(bindings -> bindings.runtime().dataSource())
                ),
                featureIssues
        ));
    }

    private PaperIntegrationManager createIntegrationManager() {
        return new PaperIntegrationManager(new PaperIntegrationManager.Dependencies(
                new PaperIntegrationManager.Environment(
                        this, Clock.systemUTC(), networkServerId(), workers, json
                ),
                new PaperIntegrationManager.Policy(
                        mode::get, this::effectiveWriteMode,
                        new net.enthusia.staff.paper.auth.ActiveDutyAuthorizationPolicy(
                                authorizationPolicy,
                                runtimeComponents.staffMode()::authorityActiveOrUnrestricted,
                                net.enthusia.staff.paper.auth.ActiveDutyAuthorizationPolicy
                                        .punishOffDutyPermission(getServer())), reasonPolicies,
                        runtimeComponents.staffMode()::authorityActive
                ),
                new PaperIntegrationManager.Stores(
                        () -> storageValue(PaperStorageBindings::punishmentService),
                        () -> storageValue(PaperStorageBindings::punishmentDraftWorkflow),
                        () -> storageValue(PaperStorageBindings::punishmentRequestService),
                        () -> storageValue(PaperStorageBindings::staffSessionStore),
                        () -> storageValue(PaperStorageBindings::reportStore),
                        () -> storageValue(PaperStorageBindings::playerDirectory),
                        () -> storageValue(bindings -> bindings.runtime().discordModerationPersistenceStore()),
                        () -> storageValue(PaperStorageBindings::economyJournalStore),
                        () -> storageValue(PaperStorageBindings::inventoryJournalStore)
                ),
                new PaperIntegrationManager.PlayerComponents(
                        runtimeComponents.freeze(),
                        runtimeComponents.visibility(),
                        runtimeComponents.vanish(),
                        runtimeComponents.inventoryContext(),
                        runtimeComponents.inventory()
                ),
                new PaperIntegrationManager.EvidenceComponents(
                        () -> chatContext, () -> muteEnforcement
                ),
                featureIssues
        ));
    }

    private String networkServerId() {
        return configurationSnapshot.restartRequired().networkServerId();
    }

    private String inventoryScopeId() {
        return configurationSnapshot.restartRequired().inventoryScopeId();
    }

    private OperationalMode effectiveWriteMode() {
        OperationalMode authoritative = mode.get();
        return authoritative == OperationalMode.ACTIVE && !channelConnected.get()
                ? OperationalMode.DEGRADED
                : authoritative;
    }

    private void startChannelClient(MariaDbRuntime runtime) {
        PaperNetworkMessageHandler messageHandler = new PaperNetworkMessageHandler(
                json,
                Clock.systemUTC(),
                playerId -> {
                    MuteEnforcementListener enforcement = muteEnforcement;
                    if (enforcement != null) {
                        enforcement.invalidate(playerId);
                    }
                },
                playerId -> {
                    var reconciler = getServer().getServicesManager().load(
                            net.enthusia.staff.paper.freeze.FreezeNetworkReconciler.class);
                    return reconciler != null && reconciler.reconcile(playerId);
                },
                integrations::deliverNetworkPunishment,
                PaperStaffModeHandoffHandler.forManager(
                        json,
                        runtimeComponents.staffMode(),
                        new PaperStaffModeHandoffHandler.TransferSnapshotHook() {
                            @Override
                            public void captureAndUpload(UUID playerId, UUID transferId) {
                                runtimeComponents.transferSnapshots().captureAndUpload(playerId, transferId);
                            }

                            @Override
                            public void stashReceived(
                                    net.enthusia.staff.domain.staff.StaffTransferSnapshot snapshot) {
                                runtimeComponents.transferSnapshots().stash(snapshot);
                            }
                        },
                        getLogger()
                )
        );
        PaperPersistentChannelFactory.Settings channel = PaperPersistentChannelFactory.snapshot(
                configurationSnapshot.restartRequired(),
                dataDirectory()
        );
        if (!channel.enabled()) {
            getLogger().warning("Persistent Velocity channel is disabled; new punishment writes remain disabled");
        }
        PaperPersistentChannelFactory.start(
                channel,
                (backendId, envelope) -> {
                    if (net.enthusia.staff.protocol.ChatBridgeMessages.HEALTH.equals(envelope.messageType())) {
                        return integrations.handleChatBridgeHealth(channel.proxyId(), envelope);
                    }
                    if (net.enthusia.staff.protocol.ChatBridgeMessages.INBOUND.equals(envelope.messageType())) {
                        return integrations.handleInboundChat(channel.proxyId(), envelope);
                    }
                    if (net.enthusia.staff.protocol.StaffPresenceNotice.TYPE.equals(envelope.messageType())) {
                        return integrations.handleStaffPresence(channel.proxyId(), envelope);
                    }
                    return messageHandler.handle(runtime.networkOutboxStore(), backendId, envelope);
                },
                state -> channelConnected.set(!lifecycle.stopping() && "CONNECTED".equals(state))
        ).ifPresent(started -> {
            if (!lifecycle.publishChannel(started)) {
                resources.close("persistent Velocity channel opened during shutdown", started);
                return;
            }
            // Bind the cross-server transfer snapshot sender (overnight/cross-server): the
            // source backend uploads its in-memory vanish/staff-mode snapshot to the proxy
            // over this channel without ever blocking the transfer on it.
            runtimeComponents.transferSnapshots().bindSender(started::send);
            integrations.bindChatChannel(started);
            runtimeComponents.staffMode().setActiveSessionListener(session -> started.send(
                    UUID.randomUUID(),
                    PaperStaffModeHandoffHandler.READY,
                    PaperStaffModeHandoffHandler.readyPayload(session.staffId(), session.sessionId()),
                    Duration.ofSeconds(2)
            ));
        });
    }

    private boolean loadReasonPolicies() {
        Optional<AtomicReasonPolicyRepository> loaded = new PaperReasonPolicyBootstrap(getLogger()).load(
                getDataFolder().toPath().resolve("reason-policies.yml"),
                reason -> setDegraded("reason-policies", reason)
        );
        loaded.ifPresent(policy -> reasonPolicies = policy);
        return loaded.isPresent();
    }

    private record StorageBootstrapContext(
            PaperStorageBindings bindings,
            BootstrapPromotion promotion
    ) {
    }

    private record BootstrapPromotion(
            Optional<OperationalMode> mode,
            Map<String, String> issues
    ) {
        private BootstrapPromotion {
            mode = mode == null ? Optional.empty() : mode;
            issues = issues == null ? Map.of() : Map.copyOf(issues);
        }
    }

}
