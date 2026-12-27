import type { Failure, Snapshot } from "./radio";

/** What the setup assistant shows: one thing at a time. */
export type Screen = "welcome" | "download" | "key" | "connect" | "done";

export interface Flow {
  /** Nothing when the assistant is not needed. */
  screen: Screen | null;
  /** The person has never heard a station: the assistant ends with the first one playing. */
  firstTime: boolean;
}

export const NO_SETUP: Flow = { screen: null, firstTime: false };

/** The problems this assistant solves with the person. Mirrors `needs_setup` in soloist.rs. */
const SETUP_FAILURES: readonly Failure[] = [
  "notInstalled",
  "noKey",
  "keyRejected",
  "expired",
  "noSession",
];

export function needsSetup(failure: Failure | null): boolean {
  return failure !== null && SETUP_FAILURES.includes(failure);
}

/** The station that starts by itself the first time, as soon as the radio is ready to play it. */
export function firstToPlay(radio: {
  status: Snapshot["status"];
  last: number | null;
  stations: readonly Pick<Snapshot["stations"][number], "available">[];
}): number | null {
  if (radio.status !== "off" || radio.last !== null) return null;
  const first = radio.stations.findIndex((station) => station.available);
  return first >= 0 ? first : null;
}

/** The next screen, from what the radio says now. The same answer keeps the same object. */
export function nextFlow(
  now: Flow,
  radio: Pick<Snapshot, "status" | "failure" | "last">,
): Flow {
  // Once the assistant opens, playing the first station does not change what it is for.
  const firstTime = now.screen === null ? radio.last === null : now.firstTime;
  const screen = nextScreen(now.screen, firstTime, radio);
  if (screen === null) return now.screen === null ? now : NO_SETUP;
  const same = screen === now.screen && firstTime === now.firstTime;
  return same ? now : { screen, firstTime };
}

function nextScreen(
  now: Screen | null,
  firstTime: boolean,
  { status, failure }: Pick<Snapshot, "status" | "failure">,
): Screen | null {
  switch (failure) {
    case "notInstalled":
      return firstTime && (now === null || now === "welcome") ? "welcome" : "download";
    case "expired":
      return "download";
    case "noKey":
    case "keyRejected":
      return "key";
    case "noSession":
      return "connect";
    case null:
      break;
    default:
      // Another problem (no internet, for example): the assistant goes on when it is over.
      return now;
  }
  if (now === null || status === "pairing" || status === "failed") return now;
  if (status === "preparing") {
    // After picking Spyral in Spotify, the radio reads the playlists.
    if (now !== "connect") return now;
    return firstTime ? "done" : null;
  }
  return firstTime ? "done" : null;
}
