/**
 * A repeating timer that keeps its pace while the tab is hidden (Design Studio).
 *
 * Chrome runs the timers of a tab that has been hidden for five minutes at most once a
 * minute. A heartbeat on `setInterval` then arrives every 60 s, the MCP server treats a
 * plugin as suspended after 30 s, and tasks are refused for half of every minute although
 * the tab can run them. The timers of a worker are not slowed down, and neither is the
 * message it posts, so the pace comes from a worker and the callback still runs on the
 * page: a tick that is handled proves that the page's event loop is alive.
 *
 * Where a worker cannot be started the page's own `setInterval` is used, as before.
 */
export interface TickerEnvironment {
    /** Starts a worker that posts a message every `intervalMs`; throws or returns null if it cannot. */
    startWorker(intervalMs: number, onTick: () => void, onError: () => void): { terminate(): void } | null;
    setInterval(callback: () => void, intervalMs: number): unknown;
    clearInterval(handle: unknown): void;
}

const browserEnvironment: TickerEnvironment = {
    startWorker(intervalMs, onTick, onError) {
        const source = `setInterval(() => postMessage(0), ${Math.max(1, Math.floor(intervalMs))});`;
        const url = URL.createObjectURL(new Blob([source], { type: "text/javascript" }));
        try {
            const worker = new Worker(url);
            worker.onmessage = onTick;
            worker.onerror = onError;
            return worker;
        } finally {
            // the worker has its own reference to the script once it is constructed
            setTimeout(() => URL.revokeObjectURL(url), 10_000);
        }
    },
    setInterval: (callback, intervalMs) => setInterval(callback, intervalMs),
    clearInterval: (handle) => clearInterval(handle as ReturnType<typeof setInterval>),
};

/**
 * Calls `onTick` on the page every `intervalMs` until the returned function is called.
 */
export function startBackgroundTicker(
    onTick: () => void,
    intervalMs: number,
    environment: TickerEnvironment = browserEnvironment
): () => void {
    let stopped = false;
    let worker: { terminate(): void } | null = null;
    let interval: unknown = null;

    const tick = () => {
        if (!stopped) {
            onTick();
        }
    };
    const useInterval = () => {
        worker?.terminate();
        worker = null;
        if (!stopped && interval === null) {
            interval = environment.setInterval(tick, intervalMs);
        }
    };

    try {
        worker = environment.startWorker(intervalMs, tick, useInterval);
    } catch {
        worker = null;
    }
    if (worker === null) {
        useInterval();
    }

    return () => {
        stopped = true;
        worker?.terminate();
        worker = null;
        if (interval !== null) {
            environment.clearInterval(interval);
            interval = null;
        }
    };
}
