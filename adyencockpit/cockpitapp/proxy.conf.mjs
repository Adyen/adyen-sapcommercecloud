// Dev-server proxy for `npm start`: the app runs on http://localhost:4200/backoffice/adyencockpit/ (the
// serve path in angular.json) and everything else under /backoffice goes to the local Backoffice. The
// browser therefore talks to one origin only: the API calls (`api/...` relative to the base href), the
// Backoffice login page and the session cookie (JSESSIONID, Path=/backoffice) all line up, and the
// servlet's same-origin check on writes (Sec-Fetch-Site) passes.
//
// Override the target with BACKOFFICE_URL, e.g. BACKOFFICE_URL=https://localhost:9002 (the default).

const target = process.env.BACKOFFICE_URL ?? 'https://localhost:9002';

/**
 * Backoffice sets `Secure` on its cookie; plain http://localhost:4200 is only trusted by some browsers.
 * Its Strict-Transport-Security header is dropped too, or the browser would pin http://localhost to https
 * and break every other local dev server on that host.
 */
function relaxCookies(proxy) {
  proxy.on('proxyRes', (proxyRes) => {
    delete proxyRes.headers['strict-transport-security'];
    const cookies = proxyRes.headers['set-cookie'];
    if (cookies) {
      proxyRes.headers['set-cookie'] = cookies.map((c) => c.replace(/;\s*Secure/gi, ''));
    }
  });
}

const common = {
  target,
  secure: false, // the local certificate is self-signed
  changeOrigin: true,
  autoRewrite: true, // Location: https://localhost:9002/... -> the dev origin
  protocolRewrite: 'http',
  configure: relaxCookies,
};

export default {
  // The cockpit API.
  '/backoffice/adyencockpit/api': common,
  // The rest of Backoffice (login page, ZK resources, ...) but not the app itself, which ng serve serves.
  '^/backoffice([/?](?!adyencockpit(/|$)).*)?$': common,
};
