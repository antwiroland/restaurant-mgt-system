/** Which browser request headers the /api/rm proxy passes on to the backend. */

/**
 * Request headers the backend reads besides content-type and authorization. Every custom header the web client sends
 * must be listed here, or it silently never reaches the backend:
 * - x-client-channel: customer orders placed from the web
 * - x-setup-token: first-administrator setup (POST /setup/admin)
 * - x-table-access: a guest's access to a table's QR pages, issued after the phone number was checked. Dropping it
 *   made every table request fail with 403, and the scan page then verified again and again until rate-limited.
 */
export const FORWARDED_REQUEST_HEADERS = ["x-client-channel", "x-setup-token", "x-table-access"] as const;

/** The browser's address as the reverse proxy in front of Next.js reported it (first hop), if any. */
export function resolveClientIp(request: { headers: Headers }): string | null {
  const forwarded = request.headers.get("x-forwarded-for");
  if (forwarded) {
    const first = forwarded.split(",")[0]?.trim();
    if (first) return first;
  }
  const realIp = request.headers.get("x-real-ip")?.trim();
  return realIp || null;
}
