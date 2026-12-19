const CACHE_VERSION = "tereka-shell-v20261206-portal-entry";
const APP_SHELL = [
  "/?workspace=portal",
  "/styles.css?v=sacco-management-redesign-20261110-2",
  "/app.i18n.js?v=member-subscriptions-20260821",
  "/app.js?v=20260807-bootstrap-1",
  "/favicon.svg?v=20260719-tereka-2",
  "/manifest.webmanifest?v=20260722-pwa-1"
];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE_VERSION)
      .then((cache) => cache.addAll(APP_SHELL))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((key) => key !== CACHE_VERSION).map((key) => caches.delete(key))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener("fetch", (event) => {
  const request = event.request;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin || url.pathname.startsWith("/api/")) return;

  if (request.mode === "navigate") {
    event.respondWith(fetch(request).catch(async () => {
      if (url.pathname === "/" && url.searchParams.get("workspace") === "portal") {
        return (await caches.match("/?workspace=portal")) || Response.error();
      }
      return Response.error();
    }));
    return;
  }

  event.respondWith(
    caches.match(request).then((cached) => {
      if (cached) return cached;
      return fetch(request).then((response) => {
        if (!response || response.status !== 200 || request.method !== "GET") return response;
        const clone = response.clone();
        caches.open(CACHE_VERSION).then((cache) => cache.put(request, clone));
        return response;
      });
    })
  );
});
