# The frontend is a static export — no Node process in production. nginx serves
# it in ~10 MB of memory, which matters on a 2 GB box already running four JVMs
# and Postgres.
#
# Build the export first:  NEXT_PUBLIC_API_URL="" npm run build
# The empty API URL is deliberate: the gateway serves this bundle from its own
# origin, so every request is relative and the site works on any address.
FROM nginx:1.27-alpine

RUN rm -rf /usr/share/nginx/html/* /etc/nginx/conf.d/default.conf
COPY nginx.conf /etc/nginx/conf.d/versus.conf
COPY out/ /usr/share/nginx/html/

EXPOSE 80
