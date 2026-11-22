// Pure SPA: rendered in the browser, served as static files from S3/CloudFront.
// The backend owns all data and auth, so there is nothing to server-render.
export const ssr = false;
export const prerender = false;
export const trailingSlash = 'never';
