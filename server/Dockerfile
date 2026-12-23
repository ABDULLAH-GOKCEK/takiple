FROM node:20-alpine
WORKDIR /app
ENV PORT=7860
COPY package.json server.js version.json ./
EXPOSE 7860
CMD ["node", "server.js"]
