// The one way out of a host page: euview's bridge (EngineBridge in Engines.kt). Messages are
// {type, ...} objects as JSON; nothing else of the app is reachable from here.
export const post = (type, data = {}) => {
  try { globalThis.euview?.post(type, JSON.stringify(data)) } catch (e) { /* the host went away */ }
}
export const params = new URLSearchParams(location.search)
export const setColours = (ground, ink, accent) => {
  const s = document.documentElement.style
  if (ground) s.setProperty('--ground', ground)
  if (ink) s.setProperty('--ink', ink)
  if (accent) s.setProperty('--accent', accent)
}
window.addEventListener('error', e => post('error', { message: String(e.message || e) }))
window.addEventListener('unhandledrejection', e => post('error', { message: String(e.reason?.message || e.reason) }))
