'use strict';
// 本地 OpenAI 兼容 mock：/v1/chat/completions
// - 决策请求（含「可用动作：」）按队列返回 DecisionPayload JSON
// - 普通动作请求（system 含「无工具分析能力」）返回纯文本观察
const http = require('http');
const PORT = 8198;

let queue = [];
let counters = { decisions: 0, generals: 0 };
let promptSizes = [];
let generalSize = 0;
let tailKept = false;

function chatResponse(content, promptTokens) {
  return JSON.stringify({
    id: 'mock-' + Date.now(),
    object: 'chat.completion',
    created: Math.floor(Date.now() / 1000),
    model: 'mock-deepseek',
    choices: [{ index: 0, message: { role: 'assistant', content }, finish_reason: 'stop' }],
    usage: { prompt_tokens: promptTokens, completion_tokens: 20, total_tokens: promptTokens + 20 },
  });
}

const server = http.createServer((req, res) => {
  let body = '';
  req.on('data', (chunk) => { body += chunk; });
  req.on('end', () => {
    if (req.method === 'POST' && req.url === '/control') {
      const payload = JSON.parse(body || '{}');
      queue = Array.isArray(payload.decisions) ? payload.decisions.slice() : [];
      counters = { decisions: 0, generals: 0 };
      promptSizes = [];
      tailKept = false;
      generalSize = Number(payload.generalSize || 0);
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ ok: true, queued: queue.length }));
      return;
    }
    if (req.method === 'GET' && req.url === '/state') {
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ queued: queue.length, counters, promptSizes, generalSize, tailKept }));
      return;
    }
    if (req.method === 'POST' && req.url.endsWith('/chat/completions')) {
      let text = '';
      try {
        const parsed = JSON.parse(body || '{}');
        text = (parsed.messages || []).map((m) => String(m.content || '')).join('\n');
      } catch (e) { /* ignore */ }
      counters.promptChars = text.length;
      promptSizes.push(text.length);
      const promptTokens = Math.max(1, Math.floor(text.length / 4));
      let content;
      if (text.includes('可用动作：')) {
        counters.decisions += 1;
        const decision = queue.length > 0 ? queue.shift() : {
          actionId: 'finish', instruction: 'finish', parameters: {},
          finish: true, finalOutput: 'MOCK-默认收尾', reason: 'queue empty',
        };
        if (text.includes('TAIL-MARKER-12345')) { tailKept = true; }
        content = JSON.stringify(decision);
      } else {
        counters.generals += 1;
        content = 'GENERAL-OBS#' + counters.generals + '：' + text.slice(-200)
          + (generalSize > 0 ? 'X'.repeat(generalSize) + ' TAIL-MARKER-12345' : '');
      }
      const out = chatResponse(content, promptTokens);
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(out);
      return;
    }
    res.writeHead(404, { 'content-type': 'application/json' });
    res.end('{"error":"not found"}');
  });
});

server.listen(PORT, '127.0.0.1', () => {
  console.log('mock-llm listening on ' + PORT);
});
