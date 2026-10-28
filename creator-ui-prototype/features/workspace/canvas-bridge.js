// One correlation table for editor commands. Each feature owns its UI state and
// chooses its timeout message; this layer only matches and releases requests.
const cEditorRequests = RFEditorRequests.create({
  peer: parent,
  listen: callback => window.addEventListener('message', callback),
  send: payload => parent.postMessage(payload, '*'),
  newId: () => crypto.randomUUID(),
  schedule: (callback, delay) => setTimeout(callback, delay),
  cancel: timer => clearTimeout(timer)
});
