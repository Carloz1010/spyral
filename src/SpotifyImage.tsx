import { type ReactNode, useEffect, useState } from "react";

const TRY_AGAIN_MS = 15_000;

interface Props {
  src: string | null;
  alt: string;
  className?: string;
  /** Shown while there is no picture, for example without internet. */
  children: ReactNode;
}

/** A picture from Spotify. Songs may keep playing without internet, but pictures do not load. */
export function SpotifyImage({ src, alt, className, children }: Props) {
  const [failed, setFailed] = useState<string | null>(null);
  const hasFailed = src !== null && failed === src;

  useEffect(() => {
    if (!hasFailed) return;
    const timer = setTimeout(() => setFailed(null), TRY_AGAIN_MS);
    return () => clearTimeout(timer);
  }, [hasFailed]);

  if (!src || hasFailed) return children;
  return (
    <img
      className={className}
      src={src}
      alt={alt}
      onError={() => setFailed(src)}
    />
  );
}
