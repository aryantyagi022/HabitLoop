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
