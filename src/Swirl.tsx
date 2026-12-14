/** Points of an Archimedean spiral, one arm of Spyral's double spiral. */
function arm(turns: number, start: number, growth: number, phase: number): string {
  const points: string[] = [];
  for (let angle = 0; angle <= turns * 2 * Math.PI; angle += 0.08) {
    const radius = start + growth * angle;
    const x = radius * Math.cos(angle + phase);
    const y = radius * Math.sin(angle + phase);
    points.push(`${x.toFixed(1)},${y.toFixed(1)}`);
  }
  return `M${points.join("L")}`;
}

const GRAY_ARM = arm(3.2, 4, 4.6, 0);
const RED_ARM = arm(3.2, 4, 4.6, Math.PI);
const SMALL_ARM = arm(2, 0.5, 1.1, 0);

/** The faint double spiral behind the radio, from the corner. Never over a picture. */
export function Swirl() {
  return (
    <svg className="swirl" viewBox="-100 -100 200 200" aria-hidden="true">
      <path d={GRAY_ARM} />
      <path className="swirl-red" d={RED_ARM} />
    </svg>
  );
}

/** A small spiral next to the station's name: it turns while music plays. */
export function OnAir({ playing }: { playing: boolean }) {
  return (
    <svg
      className={playing ? "on-air playing" : "on-air"}
      viewBox="-10 -10 20 20"
      aria-hidden="true"
    >
      <path d={SMALL_ARM} />
    </svg>
  );
}
