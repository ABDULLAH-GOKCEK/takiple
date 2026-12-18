# Hugging Face Spaces Docker Configuration for EvlatGüvende Relay Server
# Lightweight Node.js Alpine image

FROM node:18-alpine

WORKDIR /app

# Copy server entrypoint and version manifest
COPY server/server.js ./server.js
COPY server/version.json ./version.json

# Expose Hugging Face Spaces standard port
EXPOSE 7860

# Run the server - PORT is set by HF Spaces (default 7860)
CMD ["node", "server.js"]
