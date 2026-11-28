import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(fileURLToPath(new URL("..", import.meta.url)));
const read = (path) => readFileSync(join(root, path), "utf8");

const backup = read("deploy/backup.sh");
const compose = read("docker-compose.prod.yml");
const workflow = read(".github/workflows/ci.yml");
const release = read("deploy/release-v199.ps1");
const publish = read("deploy/publish-v199-apks.ps1");
const staffGradle = read("mobile/staff_app/android/app/build.gradle.kts");
const proprietorGradle = read("mobile/proprietor_app/android/app/build.gradle.kts");
const memberGradle = read("mobile/member_app/android/app/build.gradle.kts");
const preLiveAudit = read("deploy/pre-live-audit.sh");
const cutover = read("docs/pre-live-cutover.md");
const restoreDrill = read("deploy/restore-drill.sh");
const offsiteBackup = read("deploy/offsite-backup.sh");
const offsiteRuntime = read("deploy/configure-offsite-runtime.sh");
const offsiteEnvironment = read("deploy/offsite-backup.env.example");
const offsiteSchedule = read("deploy/install-offsite-schedule.sh");
const productionProperties = read("backend-java/src/main/resources/application-prod.properties");

assert(!/pg_dump[^\n]*\|\s*gzip/.test(backup), "backup must not hide pg_dump failures in a pipeline");
for (const marker of ["--file=\"$raw\"", "test -s \"$raw\"", "gzip -t \"$tmp\"", "documents_target", ".last-success"]) {
  assert(backup.includes(marker), `backup control missing: ${marker}`);
}
for (const marker of ["BACKUP_HOST_DIR", "document_data:/documents:ro", "healthcheck:"]) {
  assert(compose.includes(marker), `production backup composition missing: ${marker}`);
}
for (const marker of [
  "clamav/clamav:1.4.7",
  "clamav_data:/var/lib/clamav",
  "no-new-privileges:true",
  "mem_limit: 1536m",
  "pids_limit: 256",
  "condition: service_healthy",
]) {
  assert(compose.includes(marker), `production malware-scanning composition missing: ${marker}`);
}
assert(
  productionProperties.includes("management.endpoint.health.group.readiness.include=readinessState,documentMalwareScanner"),
  "production readiness does not include the malware scanner health contributor",
);

for (const [name, gradle] of [
  ["staff", staffGradle],
  ["proprietor", proprietorGradle],
  ["member", memberGradle],
]) {
  assert(gradle.includes("release signing is required"), `${name} release build does not fail closed`);
  assert(!/release\s*\{[\s\S]{0,500}signingConfigs\.getByName\("debug"\)/.test(gradle), `${name} release build uses debug signing`);
}

assert(release.includes("assert-production-apk-signing.ps1"), "release script does not verify APK certificates");
assert(publish.includes("assert-production-apk-signing.ps1"), "publish script does not verify APK certificates");
assert(release.includes("assert-apk-version.ps1"), "release script does not reject stale APK versions");
assert(publish.includes("assert-apk-version.ps1"), "publish script does not reject stale APK versions");
assert(workflow.includes("Run backend test suite and coverage gate"), "CI does not enforce backend coverage");
assert(!workflow.includes("./mvnw -B -ntp test -Djacoco.skip=true"), "backend CI still skips JaCoCo");
assert(workflow.includes("Require PostgreSQL integration tests to execute"), "CI does not reject skipped PostgreSQL tests");

for (const marker of [
  "SACCO_PRODUCTION_READINESS_ENABLED true",
  "SACCO_TENANT_PURGE_ENABLED false",
  "latest document archive is valid",
  ".offsite-verified",
  ".restore-verified",
  "PRELIVE_AUDIT=PASS",
  "SACCO_DOCUMENT_MALWARE_SCAN_REQUIRED true",
  "ClamAV container is healthy",
]) {
  assert(preLiveAudit.includes(marker), `pre-live audit control missing: ${marker}`);
}
for (const marker of ["Freeze a reproducible release", "Sign production mobile applications", "Pilot import and reconciliation"]) {
  assert(cutover.includes(marker), `pre-live cutover guidance missing: ${marker}`);
}

for (const marker of [
  "--network none",
  "--tmpfs /var/lib/postgresql/data",
  "psql -v ON_ERROR_STOP=1",
  "flyway_schema_history WHERE success=false",
  "Document archive contains an unsafe path",
  ".restore-verified",
  "trap cleanup EXIT",
]) {
  assert(restoreDrill.includes(marker), `isolated restore-drill control missing: ${marker}`);
}
assert(!restoreDrill.includes("current-postgres-1"), "restore drill must not address the production database container");

for (const marker of [
  "type = crypt",
  "--immutable",
  "sha256sum -c",
  '"$RCLONE_BIN" copyto',
  ".offsite-verified",
  ".offsite-sync.lock",
  "VERIFIED_EXISTING",
]) {
  assert(offsiteBackup.includes(marker), `encrypted offsite-backup control missing: ${marker}`);
}
assert(
  offsiteBackup.indexOf("sha256sum -c") < offsiteBackup.indexOf('.offsite-verified'),
  "offsite verification marker must be written only after downloaded checksum verification",
);
for (const marker of [
  "RCLONE_PASSWORD_COMMAND",
  "stat -c '%a'",
  "OFFSITE_RUNTIME=PASS",
  "listremotes",
  "tereka-crypt:",
]) {
  assert(offsiteRuntime.includes(marker), `offsite runtime control missing: ${marker}`);
}
assert(!offsiteEnvironment.includes("RCLONE_CONFIG_PASS="), "offsite environment must not contain the rclone password");
assert(offsiteEnvironment.includes("RCLONE_PASSWORD_COMMAND="), "offsite environment must use a password command");
for (const marker of ["crontab -l", "grep -Fv", "tereka-encrypted-offsite-backup", "OFFSITE_SCHEDULE=PASS"]) {
  assert(offsiteSchedule.includes(marker), `offsite schedule control missing: ${marker}`);
}

console.log("Production release controls check passed (backup integrity, release signing, coverage, PostgreSQL execution). ");
