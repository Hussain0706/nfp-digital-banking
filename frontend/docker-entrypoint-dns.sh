NS=$(awk '/^nameserver/ {print $2; exit}' /etc/resolv.conf)
case "$NS" in
  *:*) NS="[$NS]" ;;
  "") NS="127.0.0.11" ;;
esac
export NGINX_RESOLVER="${NGINX_RESOLVER:-$NS}"
export PORT="${PORT:-80}"
export BACKEND_URL="${BACKEND_URL:-http://backend:8080}"
