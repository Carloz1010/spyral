import { stationLooks } from "./stationLooks";

/** Drawn for this app. Used when Spotify has no picture for the playlist. */
export function StationIcon({ index }: { index: number }) {
  return (
    <svg className="station-icon" viewBox="0 0 24 24" aria-hidden="true">
      <path d={stationLooks[index % stationLooks.length]?.icon} />
    </svg>
  );
}
