/** Request correlation for the editor iframe. No retries or game-side effects. */
const RFEditorRequests = (() => {
  function create({peer, listen, send, newId, schedule, cancel}) {
    const pending = new Map();
    function finish(id, result) {
      const request = pending.get(id);
      if (!request) return false;
      pending.delete(id);
      cancel(request.timer);
      request.resolve(result);
      return true;
    }
    // 必须同时匹配来源窗口、回执类型与请求 ID；迟到／重复回执没有等待项时直接忽略。
    listen(event => {
      const data = event.data;
      if (event.source !== peer || !data || typeof data.id !== 'string') return;
      const request = pending.get(data.id);
      if (request && data.type === request.response) finish(data.id, data);
    });
    function request(type, payload, {response, id = newId(), timeout = 30000,
      timeoutMessage = '操作回执超时，请读取游戏状态核对；未自动重试。', uncertain = false} = {}) {
      if (typeof response !== 'string' || !response || typeof id !== 'string' || !id)
        throw Error('请求必须有明确的回执类型和身份');
      if (pending.has(id)) throw Error('请求身份正在使用');
      if (!Number.isFinite(timeout) || timeout <= 0) throw Error('请求超时必须为正数');
      return new Promise(resolve => {
        const timer = schedule(() => finish(id, {id, type:response, ok:false,
          timeout:true, uncertain, message:timeoutMessage}), timeout);
        // 先登记再发送，兼容同步回执；超时只结束等待，不能假设游戏没执行而自动重发生成／写操作。
        pending.set(id, {response, resolve, timer});
        try { send({...payload, type, id}); }
        catch (error) { finish(id, {id, type:response, ok:false, uncertain,
          message:String(error?.message || error)}); }
      });
    }
    return {request, count:response => [...pending.values()].filter(r => !response || r.response === response).length};
  }
  return {create};
})();
if (typeof module !== 'undefined' && module.exports) module.exports = RFEditorRequests;
