import logo from "./assets/spotify-full-logo-white.svg";

/** Official full logo, unmodified. Spotify asks for at least 70 px and free space around it. */
export function SpotifyLogo() {
  return <img className="spotify-logo" src={logo} alt="Spotify" />;
}
