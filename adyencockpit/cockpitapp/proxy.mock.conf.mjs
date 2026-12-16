// Dev-server proxy for `npm run start:mock`: the app's API calls go to the mock in dev-mock/ (MOCK_PORT,
// default 4300) instead of Backoffice.
const port = process.env.MOCK_PORT ?? '4300';

export default {
  '/backoffice/adyencockpit/api': {
    target: `http://127.0.0.1:${port}`,
    secure: false,
  },
};
