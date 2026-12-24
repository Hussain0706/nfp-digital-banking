# syntax=docker/dockerfile:1

FROM node:22-alpine AS builder
WORKDIR /build

COPY package.json package-lock.json ./
RUN npm ci

COPY index.html tsconfig.json tsconfig.app.json tsconfig.node.json vite.config.ts vitest.config.ts tailwind.config.js postcss.config.js ./
COPY src/ src/
RUN npm run build

FROM nginx:1.31-alpine AS runtime

RUN rm -f /etc/nginx/conf.d/default.conf
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY docker-entrypoint-dns.sh /docker-entrypoint.d/15-resolve-dns.envsh
RUN sed -i 's/\r$//' /docker-entrypoint.d/15-resolve-dns.envsh \
    && chmod +x /docker-entrypoint.d/15-resolve-dns.envsh
COPY --from=builder /build/dist /usr/share/nginx/html

ENV PORT=80
ENV BACKEND_URL=http://backend:8080

EXPOSE 80

HEALTHCHECK --interval=15s --timeout=5s --start-period=10s --retries=3 \
    CMD sh -c "wget -q -O /dev/null http://127.0.0.1:${PORT:-80}/healthz" || exit 1
