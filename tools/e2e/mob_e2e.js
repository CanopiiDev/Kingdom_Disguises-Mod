// End-to-end test for /kdis mob on a server WITHOUT ModelEngine (ModelEngine is paid, so the
// model itself can only be checked by hand). It checks the command, presets, persistence and
// that a stored mob disguise does not break anything when the model can't be shown.
// Usage: node mob_e2e.js <serverDir> <port> <version> main|prepare|restart
//   prepare must run while the server is stopped; restart runs after it.
const mineflayer = require('mineflayer');
const crypto = require('crypto');
const fs = require('fs');
const [,, dir, port, version, phase] = process.argv;
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const sleep = ms => new Promise(r => setTimeout(r, ms));
const consoleCmd = c => { log('CONSOLE>', c); fs.appendFileSync(dir + '/cmd.txt', c + '\n'); };
const serverLog = () => fs.readFileSync(dir + '/out.log', 'utf8');
const dataDir = dir + '/plugins/KingdomOpnameUtilities/disguises/data';
let failures = 0;
const check = (ok, what) => { log(ok ? 'PASS' : 'FAIL', what); if (!ok) failures++; };
const done = () => { log(failures ? `${failures} FAILURES` : 'ALL PASSED'); process.exit(failures ? 1 : 0); };

function textOf(c) {
  const skip = new Set(['color', 'font', 'insertion', 'type', 'translate', 'clickEvent', 'click_event', 'shadow_color', 'id']);
  const walk = (o, key) => {
    if (o == null) return '';
    if (typeof o === 'string') return skip.has(key) ? '' : o;
    if (typeof o !== 'object') return '';
    if (o.type === 'string' && typeof o.value === 'string') return skip.has(key) ? '' : o.value;
    if (Array.isArray(o)) return o.map(x => walk(x, key)).join('');
    return Object.entries(o).filter(([k]) => !skip.has(k)).map(([k, v]) => walk(v, k)).join('');
  };
  return walk(c, '');
}

/** The UUID an offline-mode server gives a player name. */
function offlineUuid(name) {
  const hash = crypto.createHash('md5').update('OfflinePlayer:' + name).digest();
  hash[6] = (hash[6] & 0x0f) | 0x30;
  hash[8] = (hash[8] & 0x3f) | 0x80;
  const h = hash.toString('hex');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}

function makeBot(name) {
  const bot = mineflayer.createBot({ host: '127.0.0.1', port: +port, username: name, version, auth: 'offline' });
  bot.infos = []; bot.chats = [];
  bot._client.on('player_info', p => {
    for (const e of p.data) bot.infos.push({ uuid: e.uuid, name: e.player && e.player.name });
  });
  for (const ev of ['system_chat', 'profileless_chat']) {
    bot._client.on(ev, p => bot.chats.push(textOf(p.content || p.formattedMessage || p.message)));
  }
  bot.on('kicked', r => log(name, 'kicked', JSON.stringify(r)));
  bot.on('error', e => log(name, 'error', e.message));
  return bot;
}
const spawned = bot => new Promise(r => bot.once('spawn', r));
const chatHas = (bot, s) => bot.chats.some(c => c.includes(s));
const waitFor = async (pred, ms = 10000) => { const end = Date.now() + ms; while (Date.now() < end) { if (pred()) return true; await sleep(250); } return false; };
const say = async (bot, text, ms = 1000) => { bot.chats.length = 0; bot.chat(text); await sleep(ms); };
const noErrors = since => !/Exception|Error occurred/.test(serverLog().slice(since).split('\n')
  .filter(l => /kdisguises|KingdomOpnameUtilities|modelengine/i.test(l) || /^\s+at /.test(l)).join('\n'));

(async () => {
  if (phase === 'prepare') {
    // A disguise saved by a server that had ModelEngine: a name and a mob.
    fs.mkdirSync(dataDir, { recursive: true });
    fs.writeFileSync(dataDir + '/disguises.json', JSON.stringify([{
      target: offlineUuid('Alice'), username: 'Wendy', mob: 'littleroom_wendigo', appliedAt: Date.now(),
    }], null, 2));
    for (const f of ['disguises.json.bak']) fs.rmSync(dataDir + '/' + f, { force: true });
    log('wrote stored mob disguise for Alice', offlineUuid('Alice'));
    return done();
  }

  const logStart = serverLog().length;
  if (phase === 'main') {
    check(serverLog().includes('ModelEngine not found: /kdis mob is unavailable.'), 'startup says ModelEngine is missing');
    const bob = makeBot('Bob'); await spawned(bob);
    const alice = makeBot('Alice'); await spawned(alice);
    consoleCmd('deop Bob'); consoleCmd('op Alice'); await sleep(1500);

    await say(bob, '/kdis mob Bob littleroom_wendigo');
    check(!chatHas(bob, 'now look like'), 'a player without kdisguise.mob cannot use /kdis mob');

    const suggestions = await alice.tabComplete('/kdis mob Alice ');
    const values = suggestions.map(s => (typeof s === 'string' ? s : s.match));
    check(values.includes('--reset'), 'tab completion offers --reset: ' + JSON.stringify(values.slice(0, 5)));

    await say(alice, '/kdis mob Alice littleroom_wendigo');
    check(chatHas(alice, 'need the ModelEngine plugin'), '/kdis mob explains that ModelEngine is needed');
    await say(alice, '/kdis mob Bob TestKoning');
    check(chatHas(alice, 'need the ModelEngine plugin'), '/kdis mob on another player too');
    await say(alice, '/kdis mob Alice --reset');
    check(chatHas(alice, 'no longer look like a mob'), '/kdis mob --reset works without ModelEngine');
    // The test servers keep a messages.yml from before /kdis mob: its unedited messages (help, list,
    // preset info) are updated on startup, and new messages come from the bundled defaults.
    await say(alice, '/kdis help');
    check(chatHas(alice, '/kdis mob <player> <mob>'), '/kdis help lists /kdis mob');

    await say(alice, '/kdis preset create bossmob');
    await say(alice, '/kdis preset edit bossmob mob littleroom_wendigo');
    check(chatHas(alice, 'need the ModelEngine plugin'), 'preset edit mob needs ModelEngine');
    await say(alice, '/kdis preset edit bossmob mob --reset');
    check(chatHas(alice, 'mob set to'), 'preset edit mob --reset works');
    await say(alice, '/kdis preset edit bossmob nonsense x');
    check(chatHas(alice, 'tabname, mob, shared'), 'unknown-field message lists mob');
    await say(alice, '/kdis preset info bossmob');
    // textOf() does not keep the order of styled parts, so match the parts separately.
    check(alice.chats.some(c => c.includes('Mob: ') && c.includes('-')), 'preset info shows the mob line');
    await say(alice, '/kdis preset delete bossmob');

    check(noErrors(logStart), 'no errors in the server log');
    alice.quit(); bob.quit(); await sleep(1000);
    return done();
  }

  if (phase === 'restart') {
    check(serverLog().includes('ModelEngine not found: /kdis mob is unavailable.'), 'startup says ModelEngine is missing');
    const bob = makeBot('Bob'); await spawned(bob);
    const alice = makeBot('Alice'); await spawned(alice);
    const aliceId = alice._client.uuid || offlineUuid('Alice');
    consoleCmd('op Alice'); await sleep(1500);
    check(await waitFor(() => bob.infos.some(i => i.name === 'Wendy')),
      'the name part of a stored mob disguise is still applied (Bob sees Wendy)');
    check(await waitFor(() => serverLog().includes("is disguised as mob 'littleroom_wendigo' but ModelEngine is not installed")),
      'server warns that the stored mob cannot be shown');
    await say(alice, '/kdis list');
    check(alice.chats.some(c => c.includes(' mob ') && c.includes('littleroom_wendigo')), '/kdis list shows the stored mob');
    await say(alice, '/kdis mob Alice --reset');
    check(chatHas(alice, 'no longer look like a mob'), 'mob can be cleared');
    await say(alice, '/kdis list');
    check(chatHas(alice, 'Wendy') && !chatHas(alice, 'mob littleroom_wendigo'), 'name stays, mob is gone');
    await say(alice, '/kdis undisguise');
    const stored = JSON.parse(fs.readFileSync(dataDir + '/disguises.json', 'utf8') || '[]');
    check(await waitFor(() => {
      try { return JSON.parse(fs.readFileSync(dataDir + '/disguises.json', 'utf8')).length === 0; } catch { return false; }
    }), 'undisguise removes the stored disguise (was ' + stored.length + ')');
    check(noErrors(logStart), 'no errors in the server log');
    log('alice uuid', aliceId);
    alice.quit(); bob.quit(); await sleep(1000);
    return done();
  }
  log('unknown phase', phase); process.exit(2);
})().catch(e => { console.error(e); process.exit(2); });
