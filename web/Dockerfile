# The Oakebase web app as a container image — self-contained Next server, run as a non-root user.
#
#   docker build -t oakebase-web web/
#
# Build-time: nothing secret and no backend needed (pages are rendered per request). Run-time: OAKEBASE_API_URL (where the backend is),
# CSP_MODE and TRUST_PROXY — see env/web.prod.env and deploy/README.md.

FROM node:24-alpine AS deps
WORKDIR /app
RUN corepack enable
# pnpm-workspace.yaml holds the overrides the lockfile records: without it the frozen install refuses to run.
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
RUN pnpm install --frozen-lockfile

FROM node:24-alpine AS build
WORKDIR /app
RUN corepack enable
COPY --from=deps /app/node_modules ./node_modules
COPY . .
ENV OAKEBASE_STANDALONE=1 NEXT_TELEMETRY_DISABLED=1
# The API address is read at run time; a placeholder satisfies the build's configuration check.
RUN OAKEBASE_API_URL=http://backend:8080 pnpm build

FROM node:24-alpine AS run
WORKDIR /app
ENV NODE_ENV=production NEXT_TELEMETRY_DISABLED=1 PORT=3000 HOSTNAME=0.0.0.0 TZ=UTC
RUN addgroup -S web && adduser -S web -G web \
  && rm -rf /usr/local/lib/node_modules/npm \
  && rm -f /usr/local/bin/npm /usr/local/bin/npx
COPY --from=build --chown=web:web /app/.next/standalone ./
COPY --from=build --chown=web:web /app/.next/static ./.next/static
USER web
EXPOSE 3000
HEALTHCHECK --interval=15s --timeout=5s --start-period=20s --retries=5 CMD wget -qO- http://127.0.0.1:3000/login >/dev/null || exit 1
CMD ["node", "server.js"]
