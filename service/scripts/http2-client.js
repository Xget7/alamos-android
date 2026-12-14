import { once } from 'node:events';
import { connect } from 'node:http2';
import { Limit } from '../src/wire.js';

export async function http2Client(origin, tls = {}) {
  const session = connect(origin, { ...tls, minVersion: 'TLSv1.3' });
  let failure;
  session.on('error', (error) => { failure = error; });
  try {
    await once(session, 'connect');
    if (session.alpnProtocol !== 'h2') throw new Error('The backend did not negotiate HTTP/2.');
  } catch (error) {
    session.destroy();
    throw error;
  }
  return {
    close: () => session.close(),
    async fetch(url, options = {}) {
      if (failure) throw failure;
      const stream = session.request({ ...options.headers, ':method': options.method ?? 'GET', ':path': url.pathname });
      const received = once(stream, 'response');
      stream.end(options.body);
      const [headers] = await received;
      const chunks = [];
      let length = 0;
      for await (const chunk of stream) {
        length += chunk.length;
        if (length > Limit.STREAM_BYTES) throw new Error('Response exceeds the stream size limit.');
        chunks.push(chunk);
      }
      const fields = new Headers();
      for (const [name, value] of Object.entries(headers)) if (!name.startsWith(':')) fields.set(name, value);
      return new Response(Buffer.concat(chunks), { status: headers[':status'], headers: fields });
    },
  };
}
