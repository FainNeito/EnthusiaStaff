import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import vm from 'node:vm';

const source = await readFile(new URL('../../staff-bot/src/main/resources/moderation-preview/live-minecraft-actions.js',import.meta.url),'utf8');
const identitySource = await readFile(new URL('../../staff-bot/src/main/resources/moderation-preview/real-data.js',import.meta.url),'utf8');

test('linked accounts render usernames and keep legacy UUID labels out of the display', () => {
  const context = vm.createContext({});
  vm.runInContext(identitySource,context);
  const playerId = '11111111-2222-4333-8444-555555555555';
  assert.equal(context.linkedAccountName({playerId,username:'KnownPlayer'}),'KnownPlayer');
  assert.equal(context.linkedAccountName({playerId,username:'*BedrockPlayer'}),'*BedrockPlayer');
  assert.equal(context.linkedAccountName({playerId,username:playerId}),'Unknown player');
  assert.equal(context.linkedAccountName({playerId,username:playerId.replaceAll('-','')}),'Unknown player');
  assert.equal(context.linkedAccountName({playerId}),'Unknown player');
});

function runtime(request) {
  const nodes = new Map();
  const context = vm.createContext({
    state:{session:{staging:false},deleting:new Set()},
    liveModeration:{bootstrap:{targetKey:'channel:999'}},
    liveActionCapabilities:{minecraftEnabled:true,discordEnabled:false},
    requestModerationAction:request,
    showToast:() => {},
    $:selector => {
      if (!nodes.has(selector)) nodes.set(selector,{addEventListener:() => {}});
      return nodes.get(selector);
    }
  });
  context.window = context;
  vm.runInContext(identitySource,context);
  vm.runInContext(source,context);
  context.renderMinecraftPunishment = () => {};
  context.fixture = {target:'KnownPlayer',reason:'chat.spam',explanation:'Reviewed evidence',prepared:null,result:null,busy:false,uncertain:false};
  vm.runInContext('minecraftWorkflow = fixture',context);
  return context;
}

test('Minecraft confirmation uses the prepared UUID and cannot change its configured intent', async () => {
  const calls = [];
  const prepared = {targetName:'KnownPlayer',targetId:'11111111-2222-4333-8444-555555555555',confirmationId:'22222222-2222-4333-8444-555555555555'};
  const context = runtime(async (operation,input) => {
    calls.push({operation,input});
    return operation === 'prepare' ? prepared : {state:'APPLIED',caseId:'CASE-1'};
  });
  await context.performMinecraftAction('prepare');
  context.fixture.target = 'ChangedPlayer';
  context.fixture.reason = 'Changed reason';
  await context.performMinecraftAction('confirm');
  assert.equal(calls[0].input.minecraftIntent.reasonId,'chat.spam');
  assert.equal(calls[1].input.minecraftTarget,prepared.targetId);
  assert.equal(calls[1].input.confirmationId,prepared.confirmationId);
  assert.equal(calls[1].input.minecraftIntent,undefined);
  assert.equal(context.fixture.result.caseId,'CASE-1');
});

test('an unnamed prepared player cannot be confirmed from the web panel', async () => {
  let requested = false;
  const context = runtime(async () => { requested = true; });
  context.fixture.prepared = {
    targetName:'Unknown player',targetId:'11111111-2222-4333-8444-555555555555',
    confirmationId:'22222222-2222-4333-8444-555555555555'
  };
  await context.performMinecraftAction('confirm');
  assert.equal(requested,false);
});

test('uncertain confirmation retains its draft for status recovery and blocks overlapping calls', async () => {
  let release;
  let calls = 0;
  const context = runtime(async operation => {
    calls++;
    if (operation === 'confirm') {
      await new Promise(resolve => { release = resolve; });
      throw new Error('connection lost after commit');
    }
    return {state:'APPLIED',caseId:'CASE-2'};
  });
  context.fixture.prepared = {targetName:'KnownPlayer',targetId:'11111111-2222-4333-8444-555555555555',confirmationId:'22222222-2222-4333-8444-555555555555'};
  const confirmation = context.performMinecraftAction('confirm');
  await context.performMinecraftAction('confirm');
  assert.equal(calls,1);
  release();
  await confirmation;
  assert.equal(context.fixture.uncertain,true);
  assert.equal(context.fixture.busy,false);
  await context.performMinecraftAction('status');
  assert.equal(context.fixture.uncertain,false);
  assert.equal(context.fixture.result.caseId,'CASE-2');
});
