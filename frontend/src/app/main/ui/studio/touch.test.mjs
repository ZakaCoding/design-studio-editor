// Run: node --test frontend/src/app/main/ui/studio/touch.test.mjs
// Zoom maths against Penpot's wheel formula (viewport/actions.cljs on-mouse-wheel), the install guard,
// and the release of a text tap against a model of Penpot's drawing (drawing/box.cljs).
// Gestures run in zakacoding-cloud perf/touch-e2e.mjs and tests/editor-touch-browser.mjs.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const noop = () => {};

// ---- A page small enough to read: one canvas, the text tool, a clock and frames run by hand.
let clock = 1_000_000;
Date.now = () => clock;
let frames = [], frameId = 0;
globalThis.requestAnimationFrame = fn => { frames.push({ id: ++frameId, fn }); return frameId; };
globalThis.cancelAnimationFrame = id => { frames = frames.filter(f => f.id !== id); };
class Element {
  setPointerCapture() {}
  releasePointerCapture() {}
}
class PointerEvent { constructor(type, init) { Object.assign(this, init); this.type = type; this.isTrusted = false; this.which = 0; } }
globalThis.Element = Element; globalThis.PointerEvent = PointerEvent;

// Penpot, as far as the layer can see it. A press with a drawing tool opens a drawing, shown
// `showAfter` ms later. Penpot listens for the release only `listenAfter` ms after the press (the
// snap worker's answer); a release before that is lost. A release it hears closes the drawing
// 100 ms later and opens the text editor. A press while a drawing is open starts nothing new.
const penpot = { textTool: true, showAfter: 16, listenAfter: 0, pressedAt: null, closeAt: null, editor: false, sent: [] };
const drawingShown = () => penpot.pressedAt !== null && clock - penpot.pressedAt >= penpot.showAfter;
class Canvas extends Element {
  isConnected = true;
  closest(selector) { return selector === 'svg.viewport-controls' ? this : null; }
  dispatchEvent(e) {
    penpot.sent.push(e);
    if (e.type === 'pointerdown' && penpot.pressedAt === null) penpot.pressedAt = clock;
    if (e.type === 'pointerup' && e.which === 1 && penpot.pressedAt !== null && penpot.closeAt === null && clock - penpot.pressedAt >= penpot.listenAfter) penpot.closeAt = clock + 100;
    return true;
  }
}
let canvas = new Canvas();
const listeners = {};
const doc = {
  readyState: 'loading', addEventListener: noop, head: { appendChild: noop }, createElement: () => ({ setAttribute: noop }),
  querySelector(selector) {
    if (selector === 'button[data-tool="text"][aria-pressed="true"]') return penpot.textTool ? {} : null;
    if (selector === 'svg.viewport-controls .draw-area') return drawingShown() ? {} : null;
    if (selector === '.text-editor [contenteditable="true"]') return penpot.editor ? {} : null;
    if (selector === 'svg.viewport-controls') return canvas;
    return null;
  },
};
const win = { addEventListener: (type, fn) => { (listeners[type] ||= []).push(fn); }, location: { hash: '' } };
globalThis.window = win; globalThis.document = doc;
Object.defineProperty(globalThis, 'navigator', { value: { languages: ['en'], maxTouchPoints: 0 }, configurable: true });
// Hand off: one finger edits (the state after a tap on the text tool).
globalThis.localStorage = { getItem: key => (key === 'ds-touch:hand' ? '0' : null), setItem: noop };
globalThis.location = win.location;

/** Advance the clock and run the frames due, `ms` in steps of one frame. */
function run(ms) {
  for (let t = 0; t < ms; t += 16) {
    clock += 16;
    if (penpot.closeAt !== null && clock >= penpot.closeAt) { penpot.pressedAt = null; penpot.closeAt = null; penpot.editor = true; }
    const due = frames; frames = [];
    for (const f of due) f.fn();
  }
}
/** A real (trusted) touch event through the layer's window listeners. Returns what the layer did with it. */
function finger(type, id = 1, x = 650, y = 650) {
  const e = { type, isTrusted: true, pointerType: 'touch', pointerId: id, isPrimary: id === 1, clientX: x, clientY: y, target: canvas, stopped: false, prevented: false,
    stopImmediatePropagation() { this.stopped = true; }, preventDefault() { this.prevented = true; } };
  for (const fn of listeners[type] || []) fn(e);
  return e;
}
const tap = () => { finger('pointerdown'); run(48); return finger('pointerup'); };
const sent = type => penpot.sent.filter(e => e.type === type && (type !== 'pointermove' || e.buttons === 1));
function fresh(options = {}) {
  for (const fn of listeners.blur || []) fn(); // resets the layer, ends a running tap
  frames = []; canvas = new Canvas();
  Object.assign(penpot, { textTool: true, showAfter: 16, listenAfter: 0, pressedAt: null, closeAt: null, editor: false, sent: [] }, options);
}

const { start } = await import('./touch.js');
start(); start(); // second call is a no-op
const touch = win.__dsTouch;
const penpotScale = delta => { const s = 1 + Math.abs(-0.0057 * delta); return delta > 0 ? 1 / s : s; };

test('pinch ratio maps to the wheel delta Penpot turns back into that zoom factor', () => {
  for (const r of [0.25, 0.5, 0.9, 0.99, 1, 1.01, 1.1, 2, 4]) assert.ok(Math.abs(penpotScale(touch.zoomDelta(r)) - r) < 1e-9, String(r));
  assert.ok(touch.zoomDelta(2) < 0 && touch.zoomDelta(0.5) > 0);
});

test('the install guard survives the Closure build (no dotted window.__dsTouch)', () => {
  // Advanced optimizations rename dotted properties but not string keys. A dotted
  // guard never sees the property defined by name, so the second start() throws.
  const src = readFileSync(new URL('./touch.js', import.meta.url), 'utf8').replace(/\/\/.*$/gm, '');
  assert.doesNotMatch(src, /window\.__dsTouch/);
  assert.match(src, /window\['__dsTouch'\]/);
});

test('text tap: press, then one pixel move and the release once the drawing shows', () => {
  fresh();
  const up = tap();
  assert.ok(up.stopped && up.prevented, 'the real release is replaced by ours');
  assert.equal(sent('pointerdown').length, 1);
  assert.equal(sent('pointerup').length, 0, 'no release in the task of the press');
  run(200);
  const order = penpot.sent.filter(e => e.type !== 'pointermove' || e.buttons === 1).map(e => e.type);
  assert.deepEqual(order, ['pointerdown', 'pointermove', 'pointerup']);
  assert.equal(sent('pointermove')[0].clientX, 651);
  assert.equal(sent('pointerup')[0].which, 1);
  assert.equal(sent('pointerup')[0].clientX, 650);
  assert.ok(penpot.editor, 'the text editor opened');
  run(6000);
  assert.equal(sent('pointerup').length, 1, 'no spare release after the drawing closed');
  assert.equal(frames.length, 0, 'the tap is over');
});

test('text tap: nothing is sent before Penpot shows the drawing', () => {
  fresh({ showAfter: 400 });
  tap();
  run(300);
  assert.equal(sent('pointermove').length, 0);
  assert.equal(sent('pointerup').length, 0);
  run(400);
  assert.equal(sent('pointermove').length, 1);
  assert.equal(sent('pointerup').length, 1);
  assert.ok(penpot.editor);
});

test('text tap: a release Penpot was not yet listening for is sent again', () => {
  // The failure of 12 Dec: the snap worker answers after the release.
  fresh({ listenAfter: 500 });
  tap();
  run(250);
  assert.equal(sent('pointerup').length, 1);
  assert.ok(!penpot.editor && drawingShown(), 'the first release is lost, the drawing stays open');
  run(1000);
  assert.ok(penpot.editor, 'a later release is heard');
  const ups = sent('pointerup').length;
  assert.ok(ups >= 2 && ups <= 3, String(ups));
  run(6000);
  assert.equal(sent('pointerup').length, ups, 'and then no more');
  assert.equal(sent('pointermove').length, 1, 'the move is sent once');
  assert.equal(frames.length, 0);
});

test('text tap: gives up after a bounded number of releases, and the next tap recovers', () => {
  fresh({ listenAfter: Infinity });
  tap();
  run(10_000);
  assert.equal(sent('pointerup').length, 5);
  assert.equal(frames.length, 0, 'gave up: nothing keeps running');
  assert.ok(!penpot.editor);
  const last = sent('pointerup').at(-1);
  // Penpot listens now (the worker answered at some point). The drawing of the first tap is still open.
  penpot.listenAfter = 0; penpot.sent = [];
  tap();
  run(300);
  assert.equal(sent('pointerup').length, 1);
  assert.notEqual(sent('pointerup')[0], last);
  assert.ok(penpot.editor, 'the second tap closed the drawing');
});

test('text tap: a second tap while the first is still retrying takes over', () => {
  fresh({ listenAfter: Infinity });
  tap();
  run(400);
  const before = sent('pointerup').length;
  penpot.listenAfter = 0;
  tap();
  run(100);
  assert.ok(penpot.editor || penpot.closeAt !== null);
  run(6000);
  assert.ok(sent('pointerup').length <= before + 1, 'one sequence, not two');
  assert.equal(frames.length, 0);
});

test('text tap: when Penpot does not take the press, one release and no retry', () => {
  fresh();
  canvas.dispatchEvent = function (e) { penpot.sent.push(e); return true; }; // e.g. a read-only file
  tap();
  run(500);
  assert.equal(sent('pointerup').length, 0, 'still waiting for the drawing');
  run(10_000);
  assert.equal(sent('pointermove').length, 1);
  assert.equal(sent('pointerup').length, 1);
  assert.equal(frames.length, 0);
});

test('text tap: stops when the layer resets or the canvas is gone', () => {
  fresh({ listenAfter: Infinity });
  tap(); run(400);
  const ups = sent('pointerup').length;
  for (const fn of listeners.blur) fn();
  run(6000);
  assert.equal(sent('pointerup').length, ups);

  fresh({ listenAfter: Infinity });
  tap(); run(400);
  const ups2 = sent('pointerup').length;
  canvas.isConnected = false;
  run(6000);
  assert.equal(sent('pointerup').length, ups2);
  assert.equal(frames.length, 0);
});

test('other taps and two fingers are as before', () => {
  // Another tool: the press is replayed and the real release goes to Penpot untouched.
  fresh({ textTool: false });
  const up = tap();
  assert.ok(!up.stopped && !up.prevented);
  assert.equal(sent('pointerdown').length, 1);
  run(6000);
  assert.equal(sent('pointerup').length, 0);
  assert.equal(frames.length, 0);

  // A second finger during the hold makes it a pan: no press reaches Penpot, text tool or not.
  fresh();
  finger('pointerdown', 1); run(32);
  const second = finger('pointerdown', 2, 700, 700);
  assert.ok(second.stopped && second.prevented);
  finger('pointerup', 2, 700, 700); finger('pointerup', 1);
  run(6000);
  assert.equal(sent('pointerdown').length, 0);
  assert.equal(sent('pointerup').length, 0);
});
