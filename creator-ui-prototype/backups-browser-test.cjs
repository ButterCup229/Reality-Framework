// Real bundled editor with an isolated in-memory host. Never connects to a game.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const http = require('node:http');
const {chromium} = require('C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright');
const evidence = path.resolve(process.env.BACKUP_TEST_REPORT_DIR || '../deliverables/unified-refactor-20261029/final-browser/backups');
fs.mkdirSync(evidence, {recursive:true});
const seed = structuredClone(require('./studio-seed.json'));
seed.view = 'library';
let state = {privateContent:{studio:seed}, modelContent:{}}, revision = 0, rejectCreate = false;
const records = [], calls = [], errors = [];
const server = http.createServer(async (req, res) => {
  try {
    if (req.url === '/') {
      res.setHeader('Content-Type', 'text/html;charset=utf-8');
      return res.end(fs.readFileSync(path.join(__dirname, '../reality-framework-next/versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')));
    }
    assert.equal(req.headers.authorization, 'Bearer backup-test');
    let raw = '';
    for await (const chunk of req) raw += chunk;
    const body = raw ? JSON.parse(raw) : null;
    calls.push({url:req.url, method:req.method, body});
    let result;
    if (req.url === '/api/state') {
      if (req.method === 'PUT') {
        assert.equal(body.revision, revision);
        state = body.state;
        revision++;
      }
      result = {format:1, state, revision};
    } else if (req.url === '/api/backups') {
      assert.equal(body.revision, revision);
      if (body.operation === 'create') {
        if (rejectCreate) { res.statusCode = 409; return res.end('模拟备份失败'); }
        const entry = {id:'backup-' + records.length, createdAt:Date.now(), bytes:100};
        records.unshift({entry, backup:{format:1, state:structuredClone(state)}});
        result = {entry};
      } else if (body.operation === 'list') result = {entries:records.map(r => r.entry)};
      else if (body.operation === 'read') result = {backup:records.find(r => r.entry.id === body.backupId).backup};
      else throw Error('Unexpected backup operation ' + body.operation);
    } else throw Error('Unexpected request ' + req.url);
    res.setHeader('Content-Type', 'application/json');
    res.end(JSON.stringify(result));
  } catch (error) {
    errors.push(error.stack);
    res.statusCode = 500;
    res.end(error.message);
  }
});

(async () => {
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  let browser, page;
  try {
    browser = await chromium.launch({channel:'msedge', headless:true, args:['--disable-gpu']});
    page = await browser.newPage({viewport:{width:1600, height:1050}});
    const url = 'http://127.0.0.1:' + server.address().port;
    await page.route(/^https?:\/\//, r => r.request().url().startsWith(url + '/') ? r.continue() : r.abort());
    page.on('pageerror', error => errors.push(error.message));
    page.setDefaultTimeout(8000);
    await page.goto(url + '/#backup-test');
    const ui = page.frameLocator('#codex-visualization');
    const saved = page.waitForResponse(r => r.url() === url + '/api/backups' && r.request().postDataJSON().operation === 'create');
    await ui.locator('#rf-save').click();
    await saved;
    assert.equal(records.length, 1);
    const first = records[0].entry.id;
    const createIndex = calls.findIndex(c => c.body?.operation === 'create');
    assert.equal(calls[createIndex - 1].url, '/api/state', 'create backs up the confirmed saved draft');
    assert.equal(calls[createIndex - 1].method, 'PUT');
    const originalTheme = records[0].backup.state.privateContent.studio.theme;

    // Make the stored record observably different without altering the current draft.
    records[0].backup.state.privateContent.studio.theme = 'dark';
    records[0].backup.state.privateContent.studio.density = 'compact';
    await ui.locator('[data-editor-backups]').click();
    await ui.locator(`[data-backup-restore="${first}"]`).click();
    const confirm = ui.locator('#rf-library-dialog-confirm');
    await confirm.waitFor();
    assert.equal(state.privateContent.studio.density, seed.density, 'reading a record does not restore it');

    rejectCreate = true;
    await confirm.click();
    await ui.locator('#rf-library-dialog [role="alert"]').filter({hasText:/当前草稿未完成备份/}).waitFor();
    assert.equal(records.length, 1, 'a failed protection backup must not create a phantom record');
    assert.equal(state.privateContent.studio.density, seed.density, 'failed protection backup never restores');

    rejectCreate = false;
    await confirm.click();
    await ui.locator('#rf-library-dialog').waitFor({state:'detached'});
    assert.equal(records.length, 2, 'restoring first saves the current draft as a separate record');
    assert.equal(records[0].backup.state.privateContent.studio.theme, originalTheme);
    assert.equal(state.privateContent.studio.density, 'compact');
    await page.reload();
    await ui.locator('#rf-scale').waitFor();
    assert.equal(await ui.locator('#rf-scale').inputValue(), 'compact');
    assert.ok(calls.every(c => ['/api/state', '/api/backups'].includes(c.url)), 'no publication, grant or live value write');
    assert.deepEqual(errors, []);
    await page.screenshot({path:path.join(evidence, 'restored-draft.png')});
    const report = {passed:true, checks:['save-before-backup', 'read-only record selection', 'backup failure blocks restore', 'retry releases request state', 'restore preserves previous draft', 'autosave and reload', 'no game writes'], calls: calls.map(c => ({url:c.url, method:c.method, operation:c.body?.operation})), errors};
    fs.writeFileSync(path.join(evidence, 'results.json'), JSON.stringify(report, null, 2) + '\n');
    console.log('BACKUPS_BROWSER_PASS ' + report.checks.join(', '));
  } finally {
    await browser?.close();
    await new Promise(resolve => server.close(resolve));
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
