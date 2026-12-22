import { test } from 'node:test';
import assert from 'node:assert/strict';
import { startRealtimePolling } from './realtime.js';

test('polling skips hidden tabs, prevents overlapping requests, and cleans up after logout', async () => {
  let tick;
  let listener;
  let cleared = false;
  let calls = 0;
  let finish;
  globalThis.window = {
    setInterval(callback, interval) { tick = callback; assert.equal(interval, 3000); return 7; },
    clearInterval(timer) { assert.equal(timer, 7); cleared = true; },
  };
  globalThis.document = {
    hidden: true,
    addEventListener(type, callback) { assert.equal(type, 'visibilitychange'); listener = callback; },
    removeEventListener(type, callback) { assert.equal(callback, listener); listener = null; },
  };
  const stop = startRealtimePolling(() => { calls++; return new Promise(resolve => { finish = resolve; }); });
  try {
    await tick();
    assert.equal(calls, 0);
    document.hidden = false;
    const running = listener();
    await tick();
    assert.equal(calls, 1);
    finish();
    await running;
    stop();
    await tick();
    assert.equal(calls, 1);
    assert.equal(listener, null);
    assert.equal(cleared, true);
  } finally {
    stop();
    delete globalThis.window;
    delete globalThis.document;
  }
});
