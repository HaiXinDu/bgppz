# syntax=docker/dockerfile:1

# Stage 1: Build @wz/portal, @wz/table, and @wz/admin with Node 20
# Build context can be repo root (via docker-compose.prod.yml) or frontend/.
# When building from repo root: docker build -f frontend/Dockerfile .
FROM node:20-alpine AS builder

WORKDIR /workspace/frontend

ARG VITE_PORTAL_ORIGIN=""
ARG VITE_TABLE_ORIGIN=""
ENV VITE_PORTAL_ORIGIN=${VITE_PORTAL_ORIGIN} \
    VITE_TABLE_ORIGIN=${VITE_TABLE_ORIGIN}

COPY frontend/package.json frontend/package-lock.json frontend/tsconfig.base.json ./
COPY frontend/packages/ui/package.json packages/ui/package.json
COPY frontend/apps/portal/package.json apps/portal/package.json
COPY frontend/apps/table/package.json apps/table/package.json
COPY frontend/apps/admin/package.json apps/admin/package.json

RUN --mount=type=cache,target=/root/.npm npm ci

COPY frontend/packages packages
COPY frontend/apps apps
COPY frontend/scripts scripts

RUN npm run check:i18n \
    && (npm run -w @wz/portal typecheck & p1=$!; \
        npm run -w @wz/table typecheck & p2=$!; \
        npm run -w @wz/admin typecheck & p3=$!; \
        wait $p1 && wait $p2 && wait $p3) \
    && npm run build

# Stage 2: Serve static bundles with Nginx + reverse proxy for /api and /ws
FROM nginx:1.27-alpine AS runtime

RUN rm -f /etc/nginx/conf.d/default.conf

COPY deploy/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /workspace/frontend/apps/portal/dist /usr/share/nginx/html/portal
COPY --from=builder /workspace/frontend/apps/table/dist /usr/share/nginx/html/table
COPY --from=builder /workspace/frontend/apps/admin/dist /usr/share/nginx/html/admin

EXPOSE 80

HEALTHCHECK --interval=15s --timeout=3s --start-period=10s --retries=3 \
    CMD wget -qO- http://127.0.0.1:80/portal/ >/dev/null 2>&1 || exit 1
