# Stage 1: Build TypeScript + Vite production bundle
FROM node:22-alpine AS builder
WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci

COPY index.html tsconfig.json vite.config.js* vite.config.ts tailwind.config.js postcss.config.js ./
COPY src ./src
RUN npm run build

# Stage 2: Serve static assets + reverse-proxy /api and /actuator via Nginx
FROM nginx:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /app/dist /usr/share/nginx/html

EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
