/** Minutes between a datetime-local value (read as Dhaka wall clock, UTC+6) and the real Dhaka wall clock now. */
export function minutesFromNowInDhaka(value: string): number {
  const dhakaNow = new Date()
    .toLocaleString("sv-SE", { timeZone: "Asia/Dhaka" })
    .replace(" ", "T")
    .slice(0, 16);
  return Math.abs(Date.parse(`${value}:00Z`) - Date.parse(`${dhakaNow}:00Z`)) / 60_000;
}
