// Portal scopes share this worker. Account pages and responses stay network-only.
self.addEventListener("install", () => self.skipWaiting());
self.addEventListener("activate", (event) => event.waitUntil(self.clients.claim()));

self.addEventListener("fetch", (event) => {
  const { request } = event;
  if (request.mode !== "navigate") return;
  const scope = new URL(self.registration.scope);
  const url = new URL(request.url);
  if (url.origin !== scope.origin || ![scope.pathname, `${scope.pathname}/`].includes(url.pathname)) return;
  event.respondWith(fetch(request).catch(() => new Response(
    "Tereka needs an internet connection. Reconnect and reopen the app.",
    { status: 503, headers: { "Content-Type": "text/plain; charset=utf-8", "Cache-Control": "no-store" } }
  )));
});
