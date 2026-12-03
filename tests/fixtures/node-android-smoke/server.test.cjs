const assert = require('node:assert/strict');
const { once } = require('node:events');
const test = require('node:test');
const { createServer } = require('./server.cjs');

test('serves a response using the installed npm dependency', async (t) => {
  const server = createServer();
  t.after(() => server.close());
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  const { port } = server.address();
  const response = await fetch('http://127.0.0.1:' + port);
  assert.equal(response.status, 200);
  assert.equal(await response.text(), 'Terminal Elite Node OK\n');
});
