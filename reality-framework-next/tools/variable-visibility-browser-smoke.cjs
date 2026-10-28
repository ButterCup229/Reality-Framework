const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const http = require('node:http');
const {chromium} = require(path.join(process.env.USERPROFILE, '.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'));

(async () => {
  const browser = await chromium.launch({headless: true, channel: 'msedge'});
  try {
    for (const embedded of [false, true]) {
      let state = null, revision = 0, publications = 0, published = [];
      const html = fs.readFileSync(path.resolve(__dirname, embedded
        ? '../versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html'
        : '../../creator-ui-prototype/index.html'));
      const server = http.createServer(async (req, res) => {
        if (req.url === '/') { res.setHeader('Content-Type', 'text/html; charset=utf-8'); res.end(html); return; }
        if (req.headers.authorization !== 'Bearer visibility-test') { res.writeHead(403); res.end(); return; }
        let raw = ''; for await (const chunk of req) raw += chunk;
        res.setHeader('Content-Type', 'application/json');
        if (req.url === '/api/variables') {
          const body = JSON.parse(raw);
          assert.equal(body.revision, revision);
          if (body.operation === 'publish') {
            publications++;
            published = structuredClone(state.privateContent.studio.variables);
          }
          res.end(JSON.stringify({message: '数值库已发布', definitions: published, players: [], self: 'qa', world: {}, item: {}, held: '空手'}));
          return;
        }
        if (req.url === '/api/rules') { res.end(JSON.stringify({revision: 0, rules: []})); return; }
        if (req.method === 'PUT') {
          const body = JSON.parse(raw); assert.equal(body.revision, revision);
          state = body.state; res.end(JSON.stringify({revision: ++revision})); return;
        }
        res.end(JSON.stringify({state, revision, format: 1}));
      });
      await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
      const url = 'http://127.0.0.1:' + server.address().port;
      const context = await browser.newContext({viewport: {width: 1550, height: 1000}});
      try {
        await context.route(/^https?:\/\//, route => route.request().url().startsWith(url) ? route.continue() : route.abort());
        const page = await context.newPage(), errors = [];
        page.on('pageerror', error => errors.push(error.message));
        await page.goto(url + (embedded ? '/#visibility-test' : '/'));
        const ui = page.frameLocator('#codex-visualization');
        await ui.locator('#rf-database').click();
        await ui.locator('[data-variable="player.sanity"]').click();
        const toggle = ui.locator('#rf-var-player-visible');
        assert.equal(await toggle.isChecked(), true);
        const frame = page.frames().find(candidate => candidate.parentFrame());
        const valuesBefore = await frame.evaluate(() => JSON.stringify(window.openai.widgetState.privateContent.studio.values));
        await toggle.uncheck();
        await frame.waitForFunction(() => window.openai.widgetState.privateContent.studio.variables.find(v => v.id === 'player.sanity').playerVisible === false);
        assert.match(await ui.locator('[data-variable="player.sanity"]').innerText(), /玩家不可查看/);
        assert.equal(await frame.evaluate(() => JSON.stringify(window.openai.widgetState.privateContent.studio.values)), valuesBefore);
        if (embedded) {
          assert.equal(publications, 0);
          await ui.locator('[data-db-values="publish"]').click();
          await ui.locator('#rf-library-dialog-confirm').click();
          const deadline=Date.now()+10000;while(!publications&&Date.now()<deadline)await page.waitForTimeout(30);assert.equal(publications,1);
          assert.equal(published.find(v => v.id === 'player.sanity').playerVisible, false);
          assert.equal(publications, 1);
        }
        await page.reload();
        await ui.locator('#rf-var-player-visible').waitFor();
        assert.equal(await toggle.isChecked(), false);
        await toggle.check();
        await ui.locator('#rf-undo').click();
        assert.equal(await toggle.isChecked(), false);
        assert.match(await ui.locator('#rf-inspector-content').innerText(), /仍然同步、计算/);
        await page.screenshot({path: path.resolve(__dirname, '../evidence/variable-visibility-' + (embedded ? 'embedded' : 'standalone') + '-20261012.png')});
        assert.deepEqual(errors, []);
        console.log('PASS variable visibility ' + (embedded ? 'embedded (mock authorized HTTP)' : 'standalone')
          + ': default visible, hide, preserve values, persist/reload, undo' + (embedded ? ', publish database carries false' : ''));
      } finally {
        await context.close();
        await new Promise(resolve => server.close(resolve));
      }
    }
  } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
