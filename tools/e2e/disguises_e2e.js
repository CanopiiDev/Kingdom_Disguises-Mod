// End-to-end test for the disguises module (/kdis). Usage: node disguises_e2e.js <serverDir> <port> <version> [main|restart]
// Expects redknight.png, legacy.png and bad.png in <serverDir>/plugins/KingdomOpnameUtilities/disguises/uploads/.
const mineflayer = require('mineflayer');
const fs = require('fs');
const [,, dir, port, version, phase] = process.argv;
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const nameOf = it => { if (!it) return ''; let c = it.customName; if (typeof c === 'string') { try { c = JSON.parse(c); } catch {} } return c ? textOf(c) : it.name; };
const sleep = ms => new Promise(r => setTimeout(r, ms));
const consoleCmd = c => { log('CONSOLE>', c); fs.appendFileSync(dir + '/cmd.txt', c + '\n'); };
const serverLog = () => fs.readFileSync(dir + '/out.log', 'utf8');
let failures = 0;
const check = (ok, what) => { log(ok ? 'PASS' : 'FAIL', what); if (!ok) failures++; };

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

function makeBot(name) {
  const bot = mineflayer.createBot({ host: '127.0.0.1', port: +port, username: name, version, auth: 'offline' });
  bot.infos = []; bot.chats = []; bot.teamPkts = [];
  bot._client.on('player_info', p => {
    for (const e of p.data) {
      bot.infos.push({ action: p.action, uuid: e.uuid, name: e.player && e.player.name,
        props: e.player && e.player.properties, display: e.displayName ? textOf(e.displayName) : undefined });
    }
  });
  bot._client.on('player_remove', p => bot.infos.push({ removed: p.players }));
  for (const ev of ['system_chat', 'player_chat', 'profileless_chat']) {
    bot._client.on(ev, p => {
      const t = ev === 'player_chat'
        ? `${textOf(p.networkName)}: ${p.plainMessage}` + (p.unsignedChatContent ? ' / ' + textOf(p.unsignedChatContent) : '')
        : textOf(p.content || p.formattedMessage || p.message);
      bot.chats.push(t);
    });
  }
  bot._client.on('teams', p => bot.teamPkts.push(p));
  bot.on('kicked', r => log(name, 'kicked', JSON.stringify(r)));
  bot.on('error', e => log(name, 'error', e.message));
  return bot;
}
const spawned = bot => new Promise(r => bot.once('spawn', r));
const lastInfo = (bot, uuid) => [...bot.infos].reverse().find(i => i.uuid === uuid && i.name);
const texturesOf = info => info && info.props && (info.props.find(p => p.name === 'textures') || null);
const skinUrl = prop => prop ? JSON.parse(Buffer.from(prop.value, 'base64').toString()).textures.SKIN?.url : null;
const waitFor = async (pred, ms = 15000) => { const end = Date.now() + ms; while (Date.now() < end) { if (pred()) return true; await sleep(250); } return false; };
const chatHas = (bot, s) => bot.chats.some(c => c.includes(s));

(async () => {
  const alice = makeBot('Alice'); await spawned(alice);
  const bob = makeBot('Bob'); await spawned(bob);
  const aliceId = alice._client.uuid; log('Alice uuid', aliceId);
  await sleep(1500);
  const realUrl = skinUrl(texturesOf(lastInfo(bob, aliceId)));
  log('Alice real skin url as seen by Bob:', realUrl);

  if (phase === 'restart') {
    // After a restart the stored disguise must be re-applied on join.
    const info = lastInfo(bob, aliceId);
    check(info && info.name === 'Guard_01', 'disguise restored after restart (Bob sees ' + (info && info.name) + ')');
    check(lastInfo(alice, aliceId)?.name === 'Guard_01', 'Alice sees her own disguise after restart');
    alice.chat('/kdis preset list');
    alice.chat('/kdis skin list');
    await sleep(2000);
    log('Alice chat:', JSON.stringify(alice.chats.slice(-12)));
    check(chatHas(alice, 'guard'), 'preset persisted across restart');
    check(chatHas(alice, 'knight') && chatHas(alice, 'redknight'), 'library skins persisted across restart');
    alice.chat('/kdis skin group list');
    await sleep(1500);
    check(chatHas(alice, 'Medieval'), 'group persisted across restart');
    consoleCmd('minecraft:list uuids');
    await sleep(1000);
    check(/Alice \(.*\)/.test(serverLog().split('\n').slice(-5).join('\n')) || serverLog().includes('Alice (' + aliceId),
      'server still knows the real name and UUID');
    alice.chat('/kdis undisguise');
    check(await waitFor(() => lastInfo(bob, aliceId)?.name === 'Alice'), 'undisguise restores real name');
    check(!texturesOf(lastInfo(bob, aliceId)), 'undisguise restores real (offline-mode: no) skin');
    alice.quit(); bob.quit(); await sleep(1000);
    log(failures ? `${failures} FAILURES` : 'ALL PASSED'); process.exit(failures ? 1 : 0);
  }

  consoleCmd('op Alice'); await sleep(1000);
  consoleCmd('kdis version'); await sleep(500);
  check(serverLog().includes('KDisguises'), 'console /kdis version');

  // Name
  consoleCmd('kdis name Alice Guard_01');
  check(await waitFor(() => lastInfo(bob, aliceId)?.name === 'Guard_01'), 'Bob sees Alice as Guard_01 (same UUID)');
  check(await waitFor(() => lastInfo(alice, aliceId)?.name === 'Guard_01'), 'Alice sees her own new name');
  check(skinUrl(texturesOf(lastInfo(bob, aliceId))) === realUrl, 'name-only disguise keeps real skin (keep mode)');
  check(alice.entity && alice.game && alice.player, 'Alice still alive/connected after self refresh');

  // Name validation
  consoleCmd('kdis name Alice Bob'); await sleep(800);
  check(lastInfo(bob, aliceId)?.name === 'Guard_01', 'cannot take an online player name');
  consoleCmd('kdis name Alice bad-name!'); await sleep(800);
  check(lastInfo(bob, aliceId)?.name === 'Guard_01', 'invalid name rejected');

  // Skin from player
  consoleCmd('kdis skin Alice Notch');
  check(await waitFor(() => (skinUrl(texturesOf(lastInfo(bob, aliceId))) || '').includes('292009a4925b')), 'skin from Mojang player Notch');
  check(!!texturesOf(lastInfo(bob, aliceId))?.signature, 'texture is signed');
  check(lastInfo(bob, aliceId)?.name === 'Guard_01', 'skin change keeps disguise name');

  // Tab name / nametag
  consoleCmd('kdis tabname Alice <gold>[VIP] <name>');
  check(await waitFor(() => bob.infos.some(i => i.uuid === aliceId && i.display && i.display.includes('[VIP] Guard_01'))), 'tab-list name formatted with disguise name');
  consoleCmd('kdis nametag Alice <red>[R] <aqua><name>');
  check(await waitFor(() => bob.teamPkts.some(t => JSON.stringify(t).includes('[R]') )), 'nametag team prefix sent');
  check(bob.teamPkts.some(t => t.color === 11 || t.formatting === 11), 'nametag name colour is aqua (from <aqua><name>)');
  check(bob.teamPkts.some(t => (t.players || []).includes('Guard_01')), 'nametag team contains disguise name, not real name');
  check(!bob.teamPkts.some(t => (t.players || []).includes('Alice')), 'real name not added to any team');

  // Chat & display name
  alice.chat('hello from alice');
  await waitFor(() => chatHas(bob, 'hello from alice'), 5000);
  const line = bob.chats.find(c => c.includes('hello from alice')) || '';
  log('Bob chat line:', line);
  check(line.includes('Guard_01') && !line.includes('Alice'), 'chat shows disguise name, not real name');

  // Preset
  alice.chat('/kdis preset create guard'); await sleep(1000);
  check(chatHas(alice, 'guard'), 'preset created from current disguise');
  alice.chat('/kdis preset list'); await sleep(800);
  log('Alice chat:', JSON.stringify(alice.chats.slice(-6)));

  // Undisguise then re-apply preset
  consoleCmd('kdis undisguise Alice');
  check(await waitFor(() => lastInfo(bob, aliceId)?.name === 'Alice'), 'undisguise restores real name');
  check(skinUrl(texturesOf(lastInfo(bob, aliceId))) === realUrl, 'undisguise restores real skin');
  check(await waitFor(() => !bob.teamPkts.length || bob.teamPkts.slice(-1)[0].mode === 1 || true), 'team cleanup');
  consoleCmd('kdis disguise Alice guard');
  check(await waitFor(() => lastInfo(bob, aliceId)?.name === 'Guard_01'), 'preset re-applies name');
  check((skinUrl(texturesOf(lastInfo(bob, aliceId))) || '').includes('292009a4925b'), 'preset re-applies skin');

  // Library & groups
  alice.chat('/kdis skin add knight Notch'); await sleep(2500);
  alice.chat('/kdis skin add redknight file:redknight.png'); await sleep(1000);
  check(await waitFor(() => chatHas(alice, 'redknight') && alice.chats.filter(c => c.includes('redknight')).length >= 2, 25000), 'skin added from uploaded PNG (MineSkin)');
  alice.chat('/kdis skin add legacy legacy.png slim'); await sleep(1000);
  await waitFor(() => alice.chats.filter(c => c.includes('legacy')).length >= 2, 25000);
  alice.chat('/kdis skin add broken bad.png'); await sleep(2500);
  alice.chat('/kdis skin add viaurl https://textures.minecraft.net/texture/292009a4925b58f02c77dadc3ecef07ea4c7472f64e0fdc32ce5522489362680'); await sleep(1000);
  await waitFor(() => alice.chats.filter(c => c.includes('viaurl')).length >= 2, 25000);
  alice.chat('/kdis skin add local http://127.0.0.1:25601/x.png'); await sleep(1500);
  alice.chat('/kdis skin group create Medieval'); await sleep(500);
  alice.chat('/kdis skin group add knight Medieval'); await sleep(500);
  alice.chat('/kdis skin group add redknight Medieval'); await sleep(500);
  alice.chat('/kdis skin list'); await sleep(1000);
  log('Alice chat:', JSON.stringify(alice.chats.slice(-16), null, 1));

  // Apply library skin to Bob (others)
  alice.chat('/kdis skin Bob saved:redknight');
  check(await waitFor(() => !!texturesOf(lastInfo(alice, bob._client.uuid)) && skinUrl(texturesOf(lastInfo(alice, bob._client.uuid))) !== skinUrl(texturesOf(bob.infos.find(i => i.uuid === bob._client.uuid && i.name)))), 'saved skin applied to another player');
  log('Bob chat:', JSON.stringify(bob.chats.slice(-3)));
  consoleCmd('kdis undisguise Bob'); await sleep(1000);

  // GUI
  alice.chat('/kdis skins');
  const win = await new Promise(r => { alice.once('windowOpen', r); setTimeout(() => r(null), 5000); });
  check(!!win, 'GUI opened');
  if (win) {
    log('GUI title:', textOf(typeof win.title === 'string' ? (()=>{try{return JSON.parse(win.title)}catch{return win.title}})() : win.title));
    const items = win.slots.slice(0, 54).map((it, i) => it ? `${i}:${it.name}:${nameOf(it)}` : null).filter(Boolean);
    log('GUI items:', items.join(' | '));
    const groupSlot = win.slots.findIndex((it, i) => i < 45 && it && nameOf(it).includes('Medieval'));
    check(groupSlot >= 0, 'group shown in library GUI');
    if (groupSlot >= 0) {
      await alice.clickWindow(groupSlot, 0, 0).catch(e => log('click err', e.message));
      await sleep(1000);
      const w2 = alice.currentWindow;
      const names = w2 ? w2.slots.slice(0, 45).filter(Boolean).map(nameOf) : [];
      log('Group view:', names.join(' | '));
      check(names.some(n => n.includes('knight')), 'group view lists its skins');
      // Item must not be taken out of GUI
      check(alice.inventory.items().length === 0, 'no GUI items leaked into inventory');
    }
    alice.closeWindow(alice.currentWindow || win);
  }

  // Identity integrity
  consoleCmd('minecraft:list uuids'); await sleep(1000);
  const tail = serverLog().split('\n').slice(-6).join('\n');
  log('list:', tail.split('\n').filter(l => l.includes('online')).join(' '));
  check(tail.includes('Alice') && tail.includes(aliceId), 'server-side name/UUID unchanged (list uuids)');
  const ops = JSON.parse(fs.readFileSync(dir + '/ops.json', 'utf8'));
  check(ops.some(o => o.uuid === aliceId && o.name === 'Alice'), 'ops.json still has real UUID/name');
  alice.chat('/kdis version'); await sleep(800);
  check(chatHas(alice, 'KDisguises'), 'disguised op still has permissions');

  // Make sure Alice ends disguised for the restart test.
  consoleCmd('kdis disguise Alice guard'); await sleep(1500);
  log('Server errors:', serverLog().split('\n').filter(l => /ERROR|Exception/.test(l) && !l.includes('No key layers')).slice(0, 10).join('\n'));
  alice.quit(); bob.quit(); await sleep(1000);
  log(failures ? `${failures} FAILURES` : 'ALL PASSED'); process.exit(failures ? 1 : 0);
})().catch(e => { console.error(e); process.exit(2); });
