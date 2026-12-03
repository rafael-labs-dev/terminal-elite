const http = require('node:http');
const colors = require('picocolors');

function createServer() {
  return http.createServer((_request, response) => {
    response.writeHead(200, { 'Content-Type': 'text/plain; charset=utf-8' });
    response.end(colors.createColors(false).green('Terminal Elite Node OK\n'));
  });
}

if (require.main === module) {
  createServer().listen(8080, '127.0.0.1', () => {
    console.log('http://127.0.0.1:8080');
  });
}

module.exports = { createServer };
