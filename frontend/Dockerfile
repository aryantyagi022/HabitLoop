# Build the Lit components + SvelteKit static SPA, then serve it from nginx.
# Locally nginx plays the role CloudFront plays on AWS: static files + /api/* forwarded to the backend.
FROM node:20-alpine AS build
WORKDIR /src
COPY package.json .npmrc ./
COPY components/package.json components/
COPY app/package.json app/
RUN npm install --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginx:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /src/app/build /usr/share/nginx/html
