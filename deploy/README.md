# NFP Digital Banking — Deployment Guide (Module 14)

## 1. Deployment Architecture Options & Trade-Offs

| Option | Stack | Pros | Trade-Offs |
| --- | --- | --- | --- |
| **Option 1 (Recommended)**: Single AWS EC2 Instance + Docker Compose + Nginx + Let's Encrypt | Ubuntu 24.04 EC2 (`t3.small` or `t3.medium`), Docker Compose, Host Nginx TLS, Certbot | Full control over stateful MySQL/RDS, zero cold starts, Spring `@Scheduled` cron jobs (standing instructions, FD accrual) run reliably 24/7, predictable flat cost | Manual OS patching, single instance SPOF unless paired with Amazon RDS + snapshot backups |
| **Option 2**: Managed Split (Render/Railway + Vercel/Netlify) | Backend + MySQL on Railway/Render; React SPA on Vercel/Netlify | Managed TLS and Git push deploys; minimal Linux ops | Railway/Render free/trial tiers sleep or have strict monthly compute caps; split origins require cross-site cookie (`SameSite=None; Secure`) and strict CORS management |

---

## 2. Option 1 Step-by-Step Deployment (AWS EC2 + Let's Encrypt HTTPS)

### 2.1 Security Group & Host Firewall Rules
- Inbound `22/tcp`: SSH restricted to your admin IP CIDR only (`x.x.x.x/32`)
- Inbound `80/tcp`: `0.0.0.0/0` (HTTP -> HTTPS redirect & Certbot ACME challenge)
- Inbound `443/tcp`: `0.0.0.0/0` (HTTPS traffic)
- **Do NOT open `3306` (MySQL), `8080` (Spring Boot), `1025`, or `8025` publicly.**

### 2.2 Non-Root Deploy User Setup
```bash
sudo adduser --disabled-password --gecos "" deploy
sudo usermod -aG docker deploy
sudo mkdir -p /opt/nfp-bank /var/www/certbot /var/backups/nfp-mysql
sudo chown -R deploy:deploy /opt/nfp-bank /var/backups/nfp-mysql
```

### 2.3 Least-Privilege MySQL User (if using RDS or external MySQL)
```sql
CREATE DATABASE IF NOT EXISTS meridian_bank CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER 'nfp_app'@'%' IDENTIFIED BY '<STRONG_RANDOM_DB_PASSWORD>';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES ON meridian_bank.* TO 'nfp_app'@'%';
FLUSH PRIVILEGES;
```
*(Restricted to DML + Flyway DDL privileges; no `SUPER`, `FILE`, or `DROP DATABASE` grants.)*

### 2.4 Configure Secrets & Deploy
```bash
su - deploy
cd /opt/nfp-bank
git clone <YOUR_REPO_URL> .
cp .env.example .env
# Generate a 64-char JWT secret:
openssl rand -hex 32
# Edit .env: set SPRING_PROFILES_ACTIVE=prod, strong DB_PASSWORD, JWT_SECRET, CORS_ALLOWED_ORIGINS=https://bank.example.com, real SMTP credentials
chmod 600 .env
chmod +x deploy/deploy-ec2.sh
./deploy/deploy-ec2.sh
```

### 2.5 Host Nginx + Certbot HTTPS
```bash
sudo cp /opt/nfp-bank/deploy/nginx-ec2.conf /etc/nginx/sites-available/nfp-bank.conf
# Replace bank.example.com with your domain
sudo ln -s /etc/nginx/sites-available/nfp-bank.conf /etc/nginx/sites-enabled/nfp-bank.conf
sudo nginx -t && sudo systemctl reload nginx
sudo certbot --nginx -d bank.example.com --redirect
```

### 2.6 Nightly Automated Backups & Demo Reset
Add to `deploy` user crontab (`crontab -e`):
```cron
0 2 * * * docker exec meridian-mysql mysqldump -u root -p"$MYSQL_ROOT_PASSWORD" --single-transaction meridian_bank | gzip > /var/backups/nfp-mysql/nfp-$(date +\%F).sql.gz
```
To restore demo state cleanly in non-prod:
```bash
docker exec -i meridian-mysql mysql -u root -p"$MYSQL_ROOT_PASSWORD" meridian_bank < deploy/reset-demo-data.sql
```

### 2.7 Production Checklist
- [x] `SPRING_PROFILES_ACTIVE=prod` (Swagger disabled, Actuator restricted to `/actuator/health` with `show-details: never`)
- [x] `app.security.cookie-secure=true` over HTTPS (`SameSite=Lax` + `HttpOnly`)
- [x] `JWT_SECRET` generated >= 256 bits via `openssl rand -hex 32`
- [x] No public MySQL port (`docker-compose.prod.yml` resets ports on `mysql` & `mailpit`)
- [x] GitHub Actions CI + Dependabot enabled; enable Secret Scanning in GitHub repository **Settings -> Code security**
