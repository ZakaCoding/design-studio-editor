import assert from "node:assert/strict";
import test from "node:test";
import { startBackgroundTicker, type TickerEnvironment } from "./BackgroundTicker.ts";

function fakeEnvironment(workerMode: "works" | "throws" | "missing") {
    const state = {
        workerTick: null as (() => void) | null,
        workerError: null as (() => void) | null,
        terminated: 0,
        intervals: new Map<number, () => void>(),
        cleared: 0,
    };
    let next = 1;
    const environment: TickerEnvironment = {
        startWorker(_intervalMs, onTick, onError) {
            if (workerMode === "throws") throw new Error("blocked");
            if (workerMode === "missing") return null;
            state.workerTick = onTick;
            state.workerError = onError;
            return { terminate: () => void state.terminated++ };
        },
        setInterval(callback) {
            state.intervals.set(next, callback);
            return next++;
        },
        clearInterval(handle) {
            state.cleared++;
            state.intervals.delete(handle as number);
        },
    };
    return { environment, state };
}

test("ticks come from the worker, and the page's timer is not used", () => {
    const { environment, state } = fakeEnvironment("works");
    let ticks = 0;
    const stop = startBackgroundTicker(() => ticks++, 10_000, environment);
    state.workerTick!();
    state.workerTick!();
    assert.equal(ticks, 2);
    assert.equal(state.intervals.size, 0);
    stop();
    assert.equal(state.terminated, 1);
    state.workerTick!(); // a message that was already on its way
    assert.equal(ticks, 2);
});

for (const mode of ["throws", "missing"] as const) {
    test(`without a worker (${mode}) the page's timer is used`, () => {
        const { environment, state } = fakeEnvironment(mode);
        let ticks = 0;
        const stop = startBackgroundTicker(() => ticks++, 10_000, environment);
        assert.equal(state.intervals.size, 1);
        [...state.intervals.values()][0]();
        assert.equal(ticks, 1);
        stop();
        assert.equal(state.intervals.size, 0);
    });
}

test("a worker that fails later is replaced by the page's timer, once", () => {
    const { environment, state } = fakeEnvironment("works");
    let ticks = 0;
    const stop = startBackgroundTicker(() => ticks++, 10_000, environment);
    state.workerError!();
    state.workerError!();
    assert.equal(state.terminated, 1);
    assert.equal(state.intervals.size, 1);
    [...state.intervals.values()][0]();
    assert.equal(ticks, 1);
    stop();
    assert.equal(state.cleared, 1);
    state.workerError!();
    assert.equal(state.intervals.size, 0);
});
