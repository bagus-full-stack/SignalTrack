FROM postgres:15-alpine
RUN apk add --no-cache bash rsync gnupg rclone tar
WORKDIR /src
COPY supabase/migrations ./migrations
COPY supabase/functions ./functions
COPY scripts/apply-supabase.sh scripts/backup-loop.sh /usr/local/bin/
# Applique puis reste actif : Coolify attend un conteneur qui tourne (résultat dans Runtime Logs).
# root volontaire : écrit dans le dossier monté des fonctions, qui appartient à root.
CMD ["bash", "-c", "bash /usr/local/bin/apply-supabase.sh /src && echo 'DEPLOY OK' && exec sleep infinity"]
