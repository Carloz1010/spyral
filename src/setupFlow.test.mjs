// Run with `npm test`: Node reads the TypeScript file by itself.
import assert from "node:assert/strict";
import { test } from "node:test";
import { firstToPlay, needsSetup, nextFlow, NO_SETUP } from "./setupFlow.ts";

const failed = (failure, last = null) => ({ status: "failed", failure, last });
const is = (status, last = null) => ({ status, failure: null, last });
/** The screens the person sees while the radio goes through these states. */
const walk = (states, start = NO_SETUP) => {
  let flow = start;
  return states.map((state) => (flow = nextFlow(flow, state)).screen);
};

test("someone new goes through every screen", () => {
  let flow = nextFlow(NO_SETUP, is("preparing"));
  assert.equal(flow.screen, null);
  flow = nextFlow(flow, failed("notInstalled"));
  assert.deepEqual(flow, { screen: "welcome", firstTime: true });
  // «Empezar»
  flow = { ...flow, screen: "download" };
  assert.deepEqual(
    walk(
      [
        failed("notInstalled"),
        is("preparing"),
        failed("noKey"),
        is("preparing"),
        failed("noSession"),
        is("preparing"),
        is("off"),
        is("tuning"),
        is("on", 0),
      ],
      flow,
    ),
    ["download", "download", "key", "key", "connect", "done", "done", "done", "done"],
  );
});

test("opening again goes on where the person was", () => {
  assert.deepEqual(walk([is("preparing"), failed("noKey")]), [null, "key"]);
  assert.deepEqual(walk([is("preparing"), failed("noSession")]), [null, "connect"]);
});

test("an expired Soloist only asks for the download", () => {
  const states = [failed("expired", 2), is("preparing", 2), is("tuning", 2)];
  assert.deepEqual(walk(states), ["download", "download", null]);
});

test("a rejected key only asks for the key", () => {
  const states = [failed("keyRejected", 2), is("preparing", 2), failed("keyRejected", 2), is("preparing", 2), is("on", 2)];
  assert.deepEqual(walk(states), ["key", "key", "key", "key", null]);
});

test("a lost session only asks to connect", () => {
  const states = [failed("noSession", 2), is("preparing", 2), is("on", 2)];
  assert.deepEqual(walk(states), ["connect", null, null]);
});

test("losing the internet halfway does not start over", () => {
  const states = [failed("noKey"), failed("noInternet"), is("preparing"), failed("noSession")];
  assert.deepEqual(walk(states), ["key", "key", "key", "connect"]);
});

test("with everything ready the assistant never appears", () => {
  assert.deepEqual(walk([is("preparing"), is("off"), is("on", 1), failed("closed", 1)]), [null, null, null, null]);
  assert.equal(needsSetup("closed"), false);
  assert.equal(needsSetup(null), false);
});

test("the same answer keeps the same object, so nothing is drawn again", () => {
  const flow = nextFlow(NO_SETUP, failed("noKey"));
  assert.equal(nextFlow(flow, failed("noKey")), flow);
  assert.equal(nextFlow(NO_SETUP, is("on", 1)), NO_SETUP);
});

test("the first station plays once the radio is ready, and only if nothing was heard", () => {
  const stations = [{ available: false }, { available: true }];
  const off = { status: "off", last: null, stations };
  assert.equal(firstToPlay(off), 1);
  assert.equal(firstToPlay({ ...off, status: "preparing" }), null);
  assert.equal(firstToPlay({ ...off, last: 1 }), null);
  assert.equal(firstToPlay({ ...off, stations: [{ available: false }] }), null);
});
