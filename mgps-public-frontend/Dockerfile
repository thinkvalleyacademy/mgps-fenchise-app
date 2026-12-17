# Build stage
FROM node:20-alpine AS build

WORKDIR /app

COPY package*.json ./
# patch-package runs on postinstall and needs the patches dir present.
COPY patches ./patches
RUN npm ci --legacy-peer-deps --no-audit --no-fund

COPY . .

# Use relative paths by default so nginx handles proxying internally
ARG REACT_APP_API_BASE_URL=
ENV REACT_APP_API_BASE_URL=${REACT_APP_API_BASE_URL}

RUN npm run build

# Production stage - use existing nginx:alpine
FROM nginx:1.27-alpine

COPY --from=build /app/build /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80

HEALTHCHECK --interval=30s --timeout=5s --retries=3 CMD wget -qO- http://127.0.0.1/healthz || exit 1
