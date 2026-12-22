// Vercel demo deployments use same-origin HTTP polling so session cookies stay first-party.
// Local development keeps the existing WebSocket transport.
export const realtimeTransport = import.meta.env?.VITE_REALTIME_TRANSPORT
  || (import.meta.env?.PROD ? 'polling' : 'websocket');

export function startRealtimePolling(refresh, { intervalMs = 3000 } = {}) {
  let stopped = false;
  let refreshing = false;
  async function tick() {
    if (stopped || refreshing || document.hidden) return;
    refreshing = true;
    try {
      await refresh();
    } finally {
      refreshing = false;
    }
  }
  const timer = window.setInterval(tick, intervalMs);
  document.addEventListener('visibilitychange', tick);
  return () => {
    if (stopped) return;
    stopped = true;
    window.clearInterval(timer);
    document.removeEventListener('visibilitychange', tick);
  };
}
