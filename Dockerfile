FROM node:20-alpine

WORKDIR /app

# Copy the interactive Rider Bol web prototype server & UI
COPY web-prototype ./web-prototype

# Copy real multilingual intent banks & delivery app adapters shared with the Android app
COPY app/src/main/assets ./app/src/main/assets

ENV NODE_ENV=production
ENV PORT=3000

EXPOSE 3000

CMD ["node", "web-prototype/server.js"]
