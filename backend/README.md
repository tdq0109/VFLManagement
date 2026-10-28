# VFL CRM Backend - Huong dan chay local

Backend duoc viet bang Spring Boot, Java 21, Maven Wrapper va dung Redis cho refresh token/session. File nay huong dan setup moi truong tren Windows de nguoi moi co the chay BE bang IntelliJ IDEA hoac terminal.

## 1. Yeu cau cai dat

Can cai cac phan mem sau:

- Java JDK 21
- IntelliJ IDEA Community hoac Ultimate
- Docker Desktop
- Git
- PostgreSQL hoac thong tin ket noi database do team cung cap

Kiem tra sau khi cai:

```powershell
java -version
docker --version
git --version
```

Ket qua `java -version` nen hien Java 21.

## 2. Lay source code

Clone project, sau do vao thu muc backend:

```powershell
git clone <repository-url>
cd "VFL CRM\crm"
```

Neu da co source san:

```powershell
cd "D:\Work\VFL CRM\crm"
```

## 3. Mo project bang IntelliJ IDEA

1. Mo IntelliJ IDEA.
2. Chon `Open`.
3. Chon dung thu muc backend: `crm`.
4. Doi IntelliJ import Maven xong.
5. Vao `File > Project Structure > Project`.
6. Dat `SDK` la Java 21.
7. Mo file `pom.xml`, neu IntelliJ hoi reload Maven thi chon `Load Maven Project` hoac bam nut Maven reload.

Neu IntelliJ bao Lombok/chua nhan annotation:

1. Vao `Settings > Build, Execution, Deployment > Compiler > Annotation Processors`.
2. Bat `Enable annotation processing`.
3. Reload Maven.

## 4. Chay Redis bang Docker

Backend mac dinh ket noi Redis tai `127.0.0.1:6379`.

Mo Docker Desktop truoc, sau do chay:

```powershell
docker run --name vfl-crm-redis -p 6379:6379 -d redis:7-alpine
```

Kiem tra Redis dang chay:

```powershell
docker ps
docker exec -it vfl-crm-redis redis-cli ping
```

Neu tra ve `PONG` la OK.

Dung Redis:

```powershell
docker stop vfl-crm-redis
```

Chay lai Redis da tao:

```powershell
docker start vfl-crm-redis
```

Neu can xoa container Redis de tao lai:

```powershell
docker stop vfl-crm-redis
docker rm vfl-crm-redis
```

Neu may da co Redis khac dang chay o cong `6379`, co the doi cong:

```powershell
docker run --name vfl-crm-redis -p 6380:6379 -d redis:7-alpine
$env:CRM_REDIS_PORT="6380"
```

## 5. Cau hinh database

Tu 23/09/2026, `application.yml` mac dinh tro vao **database cuc bo**, khong con tro vao
Supabase production va khong con chua mat khau nao.

### Dung mot lenh

```powershell
.\crm\tools\local_db.ps1 up
```

Script dung container `postgres:16` o cong **55433**, chay toan bo migration, roi tao tai
khoan quan tri. Sau do chi can `.\mvnw spring-boot:run` — khong can bien moi truong nao.

```
Tai khoan: admin / admin12345      (vai tro ADMIN, giu moi quyen trong catalog)
```

Cac lenh khac: `down` (xoa container), `reset` (schema sach), `status`, `seed` (tao lai tai
khoan quan tri, doi mat khau bang `-Login` / `-Password`).

Cong 55433 chu khong phai 55432: **55432 danh cho database TEST** (`CRM_TEST_DB_URL`). Dung
chung mot cong thi chay test trong luc dang mo app se dap len nhau.

### Tro sang database khac

Dat bien moi truong, **khong sua file config** — sua file la dua chuoi ket noi vao git:

```powershell
$env:CRM_DB_URL="jdbc:postgresql://<host>:5432/<database>"
$env:CRM_DB_USERNAME="<username>"
$env:CRM_DB_PASSWORD="<password>"
```

### Luu y ve Flyway

- Default profile van tat Flyway: `spring.flyway.enabled=false` (fail-closed). `local_db.ps1 up`
  da chay migration ho roi nen app khoi dong voi `ddl-auto=validate` la xong.
- Can bat thi dat `CRM_FLYWAY_ENABLED=true` — mot hanh dong co y thuc.
- **Khong migrate production bang cach khoi dong app.** Dung `tools/prod_migrate.ps1`: no co
  preflight, bat buoc backup va hoi xac nhan. Xem `docs/handoffs/PROD-V6-V10.md`.

## 6. Chay backend bang terminal

Dung Maven Wrapper co san trong repo, khong can cai Maven rieng.

PowerShell:

```powershell
.\mvnw.cmd spring-boot:run
```

Neu muon chi ro Redis port khac:

```powershell
$env:CRM_REDIS_PORT="6380"
.\mvnw.cmd spring-boot:run
```

Mac dinh backend chay o:

```text
http://localhost:8080
```

Swagger UI:

```text
http://localhost:8080/swagger-ui.html
```

OpenAPI JSON:

```text
http://localhost:8080/v3/api-docs
```

## 7. Chay backend bang IntelliJ IDEA

Cach 1: chay main class

1. Mo file `src/main/java/vn/vfl/crm/CrmApplication.java`.
2. Bam nut Run ben canh class `CrmApplication`.
3. Neu can set bien moi truong, vao `Run > Edit Configurations`.
4. Chon configuration cua `CrmApplication`.
5. Them `Environment variables`, vi du:

```text
SPRING_DATASOURCE_URL=jdbc:postgresql://<host>:5432/<database>;SPRING_DATASOURCE_USERNAME=<username>;SPRING_DATASOURCE_PASSWORD=<password>;CRM_REDIS_HOST=127.0.0.1;CRM_REDIS_PORT=6379
```

Cach 2: chay Maven goal

1. Mo tab Maven ben phai IntelliJ.
2. Vao `crm > Plugins > spring-boot`.
3. Chay `spring-boot:run`.

## 8. Build va test

Build nhanh:

```powershell
.\mvnw.cmd clean package
```

Chay unit test/integration test dang duoc cau hinh skip database neu khong bat flag DB:

```powershell
.\mvnw.cmd test
```

Neu can chay test voi database local:

1. Tao database PostgreSQL local theo `tools/setup_test_db.sql`.
2. Set bien moi truong:

```powershell
$env:CRM_TEST_DB_PASSWORD="crm_test_pw"
$env:CRM_TEST_ADMIN_PASSWORD="<postgres-local-password>"
.\mvnw.cmd test -Dcrm.test.db=true
```

## 9. Loi thuong gap

### Khong ket noi duoc Redis

Kiem tra container:

```powershell
docker ps
docker exec -it vfl-crm-redis redis-cli ping
```

Neu container chua chay:

```powershell
docker start vfl-crm-redis
```

### Port 6379 da duoc su dung

Chay Redis tren cong khac va set `CRM_REDIS_PORT`:

```powershell
docker run --name vfl-crm-redis -p 6380:6379 -d redis:7-alpine
$env:CRM_REDIS_PORT="6380"
.\mvnw.cmd spring-boot:run
```

### Java version khong dung

Neu `java -version` khong phai Java 21, can sua `JAVA_HOME` tro toi JDK 21, sau do mo terminal moi:

```powershell
echo $env:JAVA_HOME
java -version
```

### IntelliJ khong tai dependency

Thu cac cach sau:

```powershell
.\mvnw.cmd dependency:resolve
```

Sau do trong IntelliJ bam Maven reload.

### Backend start duoc nhung API bi 401

Phan lon API can dang nhap/JWT. Dung endpoint auth truoc:

```text
POST /api/auth/login
```

Co the dung Swagger UI tai `http://localhost:8080/swagger-ui.html` de test API.

## 10. Checklist truoc khi bao da chay duoc

- `java -version` hien Java 21.
- Docker Desktop dang chay.
- `docker exec -it vfl-crm-redis redis-cli ping` tra ve `PONG`.
- Database dev/local ket noi duoc.
- `.\mvnw.cmd spring-boot:run` start thanh cong.
- Mo duoc `http://localhost:8080/swagger-ui.html`.
