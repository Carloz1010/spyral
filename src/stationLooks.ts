interface Look {
  background: string;
  ink: string;
  /** Path of a 24 x 24 icon drawn for this app. */
  icon: string;
}

/** One per station, in the order of stations.json. */
export const stationLooks: Look[] = [
  {
    // Flame
    background: "#f0997b",
    ink: "#4a1b0c",
    icon: "M12 3c1 3.5 5.5 5.5 5.5 10.5a5.5 5.5 0 0 1-11 0c0-2 1-3.5 2-4.5.3 1.5 1 2.3 2 2.5C10 8.5 10.5 5.5 12 3z",
  },
  {
    // Musical notes
    background: "#fac775",
    ink: "#412402",
    icon: "M9 17.5V6l10-2v11.5M9 17.5a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0zM19 15.5a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0z",
  },
  {
    // Star
    background: "#85b7eb",
    ink: "#042c53",
    icon: "M12 3.5l2.6 5.4 5.9.8-4.3 4.1 1 5.9L12 16.9l-5.2 2.8 1-5.9L3.5 9.7l5.9-.8z",
  },
  {
    // Radio
    background: "#afa9ec",
    ink: "#26215c",
    icon: "M4 9h16v10H4zM7 9l9-5M11 14a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM14 12.5h3M14 15.5h3",
  },
];
