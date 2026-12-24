/** A spot on openstreetmap.org. Only ever a link the user clicks: nothing is sent by itself. */
export const osmUrl = (lat: number, lon: number) => {
  const [a, b] = [lat.toFixed(6), lon.toFixed(6)];
  return `https://www.openstreetmap.org/?mlat=${a}&mlon=${b}#map=17/${a}/${b}`;
};
