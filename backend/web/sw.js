// Shows the pushes the alert worker sends. Kept free of libraries so there is little to go wrong.
self.addEventListener('push', (event) => {
  const data = event.data?.json() ?? {};
  const { title = 'StayAccountable', body = '' } = data.notification ?? {};
  // iPhone drops the subscription if a push shows nothing.
  event.waitUntil(self.registration.showNotification(title, { body, icon: '/icon-192.png' }));
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  event.waitUntil(clients.openWindow('/'));
});
