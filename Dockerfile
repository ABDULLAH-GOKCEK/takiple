FROM node:20-alpine
WORKDIR /app
COPY package.json server.js KalkanRehber-Release.apk* ./
EXPOSE 8765
CMD ["node", "server.js"]
