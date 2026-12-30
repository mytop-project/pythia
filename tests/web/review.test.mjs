// One Review queue (UX review A18): node --test tests/web/*.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const R = require('../../pythia/ui/desktop/web/review.js');
const game = (id, paths, extra = {}) => ({ id, variants: paths.map((path) => ({ path })), updates: [], unidentified: false, ...extra });

test('a game in several sections counts once', () => {
  const games = [game('novel', ['/l/n1', '/l/n2'], { updates: [{ version: '2' }] }), game('copy', ['/l/c'])];
  const q = R.queue({
    games,
    decisions: [{ path: '/l/n2' }],
    clusters: [{ members: [{ game_id: 'novel' }, { game_id: 'copy' }] }],
  });
  assert.equal(q.affected, 2);
  assert.equal(q.decisions[0].gameId, 'novel');
  assert.equal(q.updates.length, 1);
});

test('a decision on an unrecorded folder and a download each count', () => {
  const q = R.queue({ games: [game('x', ['/a'], { unidentified: true })], decisions: [{ path: '/new' }], detected: [{ path: '/dl/game.zip' }] });
  assert.equal(q.affected, 3);
  assert.equal(q.decisions[0].gameId, null);
  assert.equal(q.unidentified.length, 1);
  assert.equal(q.downloads.length, 1);
});

test('an empty queue counts nothing', () => {
  const q = R.queue({});
  assert.equal(q.affected, 0);
  assert.deepEqual(q.conflicts, []);
});

test('only local observed Steam manifest updates appear in Downloads', () => {
  const native = { source: 'steam', evidence: 'local_manifest', appid: '620', version: null };
  const mine = game('here', ['/games/here'], { mine: true, updates: [native] });
  const remote = game('remote', ['/games/remote'], { mine: false, updates: [native] });
  const other = game('other', ['/games/other'], { mine: true, updates: [{ source: 'f95checker', version: '2' }] });
  const unverified = game('unverified', ['/games/unverified'], { mine: true, updates: [{ source: 'steam', version: '2' }] });
  assert.deepEqual(R.steamUpdates([mine, remote, other, unverified]), [mine]);
  assert.equal(R.steamUpdate(mine), native);
  assert.equal(R.steamUpdate(remote), undefined);
  assert.equal(R.steamUpdate(unverified), undefined);
  assert.equal(R.queue({ games: [mine, remote, other, unverified] }).updates.length, 4);
});

test('exact local Steam row is distinct from another provider reporting the same version', () => {
  const steam = { source: 'steam', evidence: 'local_manifest', appid: '620', version: '101' };
  const other = { source: 'f95checker', thread_id: 620, version: '101' };
  const mine = game('here', ['/games/here'], { mine: true, updates: [other, steam] });
  assert.equal(R.steamUpdate(mine), steam);
  assert.equal(R.matchesSteamUpdate(mine, steam), true);
  assert.equal(R.matchesSteamUpdate(mine, other), false);
  assert.equal(R.matchesSteamUpdate(mine, { ...steam, appid: '621' }), false);
  assert.equal(R.matchesSteamUpdate(mine, { ...steam, version: '102' }), false);
  assert.equal(R.steamUpdate({ ...mine, updates: [steam, { ...steam }] }), undefined);
});
