import assert from "node:assert/strict";
import test from "node:test";
import { PenpotUtils } from "./PenpotUtils.ts";

// ---------------------------------------------------------------------------
// Minimal penpot global mock
// ---------------------------------------------------------------------------

function makeVariantComponent(calls: string[]) {
    return {
        isVariant: () => true,
        setVariantProperty: (pos: number, value: string) => {
            calls.push(`setVariantProperty(${pos}, ${value})`);
        },
    };
}

function makeMockPenpot(variantComps: ReturnType<typeof makeVariantComponent>[]) {
    const variants = {
        renamePropertyCalls: [] as string[],
        addPropertyCount: 0,
        renameProperty(pos: number, name: string) {
            this.renamePropertyCalls.push(`${pos}:${name}`);
        },
        addProperty() {
            this.addPropertyCount++;
        },
        variantComponents() {
            return variantComps;
        },
    };

    const container = { variants };

    return {
        mock: {
            utils: {
                types: {
                    isVariantComponent: (c: any) => c.isVariant(),
                },
            },
            createVariantFromComponents: (_shapes: any[]) => container,
        } as any,
        variants,
        container,
    };
}

// ---------------------------------------------------------------------------
// Tests
// ---------------------------------------------------------------------------

test("createVariantContainer — single property: renames Property 1 and sets values", () => {
    const calls: string[] = [];
    const comps = [makeVariantComponent(calls), makeVariantComponent(calls), makeVariantComponent(calls)];
    const { mock, variants } = makeMockPenpot(comps);

    (globalThis as any).penpot = mock;

    PenpotUtils.createVariantContainer([
        { shape: {} as any, properties: { Size: "Small" } },
        { shape: {} as any, properties: { Size: "Medium" } },
        { shape: {} as any, properties: { Size: "Large" } },
    ]);

    // renameProperty(0, "Size") — no addProperty since there's only one property
    assert.deepEqual(variants.renamePropertyCalls, ["0:Size"]);
    assert.equal(variants.addPropertyCount, 0);

    // each component gets setVariantProperty(0, value)
    assert.deepEqual(calls, [
        "setVariantProperty(0, Small)",
        "setVariantProperty(0, Medium)",
        "setVariantProperty(0, Large)",
    ]);
});

test("createVariantContainer — two properties: renames first, adds and renames second, sets all values", () => {
    const calls: string[] = [];
    const comps = [makeVariantComponent(calls), makeVariantComponent(calls)];
    const { mock, variants } = makeMockPenpot(comps);

    (globalThis as any).penpot = mock;

    PenpotUtils.createVariantContainer([
        { shape: {} as any, properties: { Size: "Small", State: "Default" } },
        { shape: {} as any, properties: { Size: "Large", State: "Hover" } },
    ]);

    // Property 1 renamed to Size; addProperty() called once; Property 2 renamed to State
    assert.deepEqual(variants.renamePropertyCalls, ["0:Size", "1:State"]);
    assert.equal(variants.addPropertyCount, 1);

    // comp 0: pos 0 = Small, pos 1 = Default; comp 1: pos 0 = Large, pos 1 = Hover
    assert.deepEqual(calls, [
        "setVariantProperty(0, Small)",
        "setVariantProperty(1, Default)",
        "setVariantProperty(0, Large)",
        "setVariantProperty(1, Hover)",
    ]);
});

test("createVariantContainer — property name order follows first-seen order across components", () => {
    const calls: string[] = [];
    const comps = [makeVariantComponent(calls), makeVariantComponent(calls)];
    const { mock, variants } = makeMockPenpot(comps);

    (globalThis as any).penpot = mock;

    // "Color" appears first in comp[0]; "Size" appears first in comp[0] too
    PenpotUtils.createVariantContainer([
        { shape: {} as any, properties: { Color: "Red", Size: "Small" } },
        { shape: {} as any, properties: { Color: "Blue", Size: "Large" } },
    ]);

    assert.deepEqual(variants.renamePropertyCalls, ["0:Color", "1:Size"]);
    assert.deepEqual(calls, [
        "setVariantProperty(0, Red)",
        "setVariantProperty(1, Small)",
        "setVariantProperty(0, Blue)",
        "setVariantProperty(1, Large)",
    ]);
});

test("createVariantContainer — returns the container from createVariantFromComponents", () => {
    const { mock, container } = makeMockPenpot([]);
    (globalThis as any).penpot = mock;

    const result = PenpotUtils.createVariantContainer([{ shape: {} as any, properties: { X: "1" } }]);

    assert.equal(result, container);
});

// ---------------------------------------------------------------------------
// findShapes root handling
// (community report https://community.penpot.app/t/mcp-api-issue-list/10700
// issue #15: including the matching root itself is a footgun — a predicate
// meant for descendants can accidentally select and mutate the container).
// ---------------------------------------------------------------------------

function makeShapeTree() {
    const childA = { name: "child-a", fills: [{}] };
    const childB = { name: "child-b", fills: [{}] };
    const root = { name: "root", fills: [{}], children: [childA, childB] };
    return { root, childA, childB };
}

test("findShapes — matches descendants of the given root", () => {
    const { root, childA, childB } = makeShapeTree();

    const result = PenpotUtils.findShapes((s: any) => s.fills.length > 0, root as any);

    assert.ok(result.includes(childA as any));
    assert.ok(result.includes(childB as any));
});

test("findShapes — excludes the root shape itself from the results", () => {
    const { root } = makeShapeTree();

    const result = PenpotUtils.findShapes((s: any) => s.fills.length > 0, root as any);

    assert.ok(!result.includes(root as any));
});

// ---------------------------------------------------------------------------
// exportImage: bitmap size cap (Design Studio)
// ---------------------------------------------------------------------------

function makeShape(
    bounds: { x: number; y: number; width: number; height: number },
    extra: Record<string, unknown> = {}
) {
    const exports: any[] = [];
    const shape: any = {
        type: "rectangle",
        parent: {},
        bounds,
        export: async (config: any) => {
            exports.push(config);
            return new Uint8Array([1, 2, 3]);
        },
        ...extra,
    };
    return { shape, exports };
}

test("exportScale — keeps scale 1 for a bitmap that fits and never enlarges", () => {
    assert.equal(PenpotUtils.exportScale(100, 50), 1);
    assert.equal(PenpotUtils.exportScale(2048, 2048), 1);
    assert.equal(PenpotUtils.exportScale(0, 0), 1);
    assert.equal(PenpotUtils.exportScale(NaN, 10), 1);
    assert.equal(PenpotUtils.exportScale(5000, 10, 0), 1);
});

test("exportScale — the longest side of a larger bitmap ends within the limit", () => {
    for (const [width, height] of [
        [2049, 10],
        [4096, 1024],
        [1440, 12000],
        [8192, 8192],
        [100000, 3],
        [3333.3, 7777.7],
    ]) {
        const scale = PenpotUtils.exportScale(width, height);
        assert.ok(scale > 0 && scale < 1, `scale ${scale}`);
        assert.ok(Math.ceil(Math.max(width, height) * scale) <= PenpotUtils.MAX_EXPORT_SIDE, `${width}x${height}`);
    }
    assert.equal(PenpotUtils.exportScale(4096, 1024), 0.5);
    assert.equal(PenpotUtils.exportScale(1000, 500, 100), 0.1);
});

test("exportBounds — a clipping board counts alone, an unclipped one includes its children", () => {
    const child = makeShape({ x: 900, y: 0, width: 400, height: 100 }).shape;
    const clipped = makeShape(
        { x: 0, y: 0, width: 1000, height: 500 },
        { type: "board", clipContent: true, children: [child] }
    ).shape;
    const open = makeShape(
        { x: 0, y: 0, width: 1000, height: 500 },
        { type: "board", clipContent: false, children: [child] }
    ).shape;
    assert.deepEqual(PenpotUtils.exportBounds(clipped), { x: 0, y: 0, width: 1000, height: 500 });
    assert.deepEqual(PenpotUtils.exportBounds(open), { x: 0, y: 0, width: 1300, height: 500 });
});

test("exportBounds — the page root is the union of its children, null when empty", () => {
    const a = makeShape({ x: -100, y: 0, width: 200, height: 100 }).shape;
    const b = makeShape({ x: 5000, y: 3000, width: 1000, height: 1000 }).shape;
    const root = makeShape({ x: 0, y: 0, width: 0.01, height: 0.01 }, { parent: null, children: [a, b] }).shape;
    const empty = makeShape({ x: 0, y: 0, width: 0.01, height: 0.01 }, { parent: null, children: [] }).shape;
    assert.deepEqual(PenpotUtils.exportBounds(root), { x: -100, y: 0, width: 6100, height: 4000 });
    assert.equal(PenpotUtils.exportBounds(empty), null);
});

test("exportBounds — the page root as the Plugin API reports it: clipContent true, still its children", () => {
    const a = makeShape({ x: -100, y: 0, width: 200, height: 100 }).shape;
    const b = makeShape({ x: 5000, y: 3000, width: 1000, height: 1000 }).shape;
    const root = makeShape(
        { x: 0, y: 0, width: 0.01, height: 0.01 },
        { type: "board", parent: null, clipContent: true, children: [a, b] }
    ).shape;
    assert.deepEqual(PenpotUtils.exportBounds(root), { x: -100, y: 0, width: 6100, height: 4000 });
});

test("exportBounds — hidden first-level shapes are left out of a page, as the renderer leaves them out", () => {
    const shown = makeShape({ x: 0, y: 0, width: 400, height: 300 }).shape;
    const hidden = makeShape({ x: 5000, y: 5000, width: 300, height: 300 }, { hidden: true }).shape;
    const root = makeShape(
        { x: 0, y: 0, width: 0.01, height: 0.01 },
        { type: "board", parent: null, clipContent: true, children: [shown, hidden] }
    ).shape;
    assert.deepEqual(PenpotUtils.exportBounds(root), { x: 0, y: 0, width: 400, height: 300 });
    const onlyHidden = makeShape(
        { x: 0, y: 0, width: 0.01, height: 0.01 },
        { type: "board", parent: null, clipContent: true, children: [hidden] }
    ).shape;
    assert.equal(PenpotUtils.exportBounds(onlyHidden), null);
});

test("exportBounds — below the root a hidden child still counts: the renderer draws its room", async () => {
    const shown = makeShape({ x: 0, y: 0, width: 500, height: 300 }).shape;
    const hidden = makeShape({ x: 6000, y: 0, width: 500, height: 300 }, { hidden: true }).shape;
    const { shape, exports } = makeShape(
        { x: 0, y: 0, width: 500, height: 300 },
        { type: "board", clipContent: false, children: [shown, hidden] }
    );
    assert.deepEqual(PenpotUtils.exportBounds(shape), { x: 0, y: 0, width: 6500, height: 300 });
    await PenpotUtils.exportImage(shape, "shape", false);
    assert.ok(Math.ceil(6500 * exports[0].scale) <= 2048, String(exports[0].scale));
});

test("exportImage — a large page is scaled down to the cap", async () => {
    const big = makeShape({ x: 0, y: 0, width: 6100, height: 4000 }).shape;
    const { shape, exports } = makeShape(
        { x: 0, y: 0, width: 0.01, height: 0.01 },
        { type: "board", parent: null, clipContent: true, children: [big] }
    );
    await PenpotUtils.exportImage(shape, "shape", false);
    assert.equal(exports.length, 1);
    assert.equal(exports[0].type, "png");
    assert.ok(Math.ceil(6100 * exports[0].scale) <= 2048 && 6100 * exports[0].scale > 2040, String(exports[0].scale));
});

test("exportBounds — a text counts with its text bounds", () => {
    const text = makeShape(
        { x: 0, y: 0, width: 10, height: 10 },
        { type: "text", textBounds: { x: 0, y: 0, width: 300, height: 40 } }
    ).shape;
    assert.deepEqual(PenpotUtils.exportBounds(text), { x: 0, y: 0, width: 300, height: 40 });
});

test("exportImage — a small shape is exported at scale 1", async () => {
    const { shape, exports } = makeShape({ x: 0, y: 0, width: 800, height: 600 });
    const bytes = await PenpotUtils.exportImage(shape, "shape", false);
    assert.deepEqual(exports, [{ type: "png" }]);
    assert.deepEqual(bytes, new Uint8Array([1, 2, 3]));
});

test("exportImage — a large shape is scaled down to the cap", async () => {
    const { shape, exports } = makeShape({ x: 0, y: 0, width: 8192, height: 4096 });
    await PenpotUtils.exportImage(shape, "shape", false);
    assert.deepEqual(exports, [{ type: "png", scale: 0.25 }]);
});

test("exportImage — the cap is a parameter", async () => {
    const { shape, exports } = makeShape({ x: 0, y: 0, width: 8192, height: 4096 });
    await PenpotUtils.exportImage(shape, "shape", false, 4096);
    assert.deepEqual(exports, [{ type: "png", scale: 0.5 }]);
});

test("exportImage — SVG exports are not scaled", async () => {
    const { shape, exports } = makeShape({ x: 0, y: 0, width: 8192, height: 4096 });
    await PenpotUtils.exportImage(shape, "shape", true);
    assert.deepEqual(exports, [{ type: "svg" }]);
});

test("exportImage — an empty page is exported as it was before", async () => {
    const { shape, exports } = makeShape({ x: 0, y: 0, width: 0.01, height: 0.01 }, { parent: null, children: [] });
    await PenpotUtils.exportImage(shape, "shape", false);
    assert.deepEqual(exports, [{ type: "png" }]);
});
