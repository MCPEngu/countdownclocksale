# CI/CD & Security Architecture — Countdown Clock Sale (Android / OneUI 8)

Automated CI/CD and security pipeline for an Android **AGP 9.3.2 (Built-in Kotlin 2.4)** + **Samsung OneUI 8 / SESL (`compileSdk = 37.1`)** codebase.

```
Developer Push / PR
        │
        ▼
┌─────────────────────────────────────────────────────────────────────────┐
│ 1. SHIFT-LEFT SECURITY (Parallel)                                       │
│    • Secret Detection: Gitleaks v8.24 (0 leaks across git history)      │
│    • Custom SAST: Semgrep (Intent redirection, PendingIntent, PwnRequest│
│      & cleartext manifest rules)                                        │
│    • IaC & Container Audit: Trivy v0.60 config scan (0 Critical/High)   │
├─────────────────────────────────────────────────────────────────────────┤
│ 2. ANDROID & SAMSUNG ONEUI STATIC ANALYSIS                              │
│    • ./gradlew :app:lintDebug (0 errors, Tribalfs OneUI custom rules)   │
│    • Outputs XML (Jenkins warnings-ng & SonarQube) + SARIF 2.1.0        │
├─────────────────────────────────────────────────────────────────────────┤
│ 3. UNIT TESTS & HARD >80% JACOCO COVERAGE GATE                          │
│    • ./gradlew :app:testDebugUnitTest :app:jacocoTestReport             │
│    • ./gradlew :app:jacocoTestCoverageVerification (min >= 80% enforced)│
│    • Measured: 90.3% Line Coverage (569/630) · 88.5% Instruction Cov.   │
├─────────────────────────────────────────────────────────────────────────┤
│ 4. SONARQUBE SAST & QUALITY GATE                                        │
│    • ./gradlew sonar + waitForQualityGate(abortPipeline: true)          │
│    • Enforces >= 80% coverage, 0 vulnerabilities, 'A' Security Rating   │
├─────────────────────────────────────────────────────────────────────────┤
│ 5. SUPPLY-CHAIN SBOM & REPRODUCIBLE R8 APK RELEASE                      │
│    • CycloneDX 1.6 SBOM (build/reports/sbom-cyclonedx.json)             │
│    • Trivy SBOM scan (--severity CRITICAL --exit-code 1 -> 0 CVEs)      │
│    • R8-shrunk Release APK (22 MB -> 5.1 MB, -76.8%) + SHA-256 + Scratch│
└─────────────────────────────────────────────────────────────────────────┘
```

---

## Key Files

| File | Purpose |
|---|---|
| [`Dockerfile`](../Dockerfile) | 4-stage BuildKit Dockerfile (`sdk-base` → non-root `ci-runner` UID 1001 → cached `verify-and-build` → zero-OS `FROM scratch AS artifacts`) |
| [`.dockerignore`](../.dockerignore) | Minimizes Docker build context and excludes secrets/keystores (defense-in-depth alongside BuildKit `--secret` mounts) |
| [`compose.yaml`](../compose.yaml) | Docker Compose v2 stack: PostgreSQL 16 + SonarQube 25.3 + Jenkins LTS (JDK 21) with `service_healthy` dependency ordering |
| [`compose.override.yaml`](../compose.override.yaml) | Loopback-only (`127.0.0.1`) port bindings, Compose Watch for JCasC, and read-only SESL `mavenLocal` mount |
| [`Jenkinsfile`](../Jenkinsfile) | Declarative Jenkins pipeline with parallel Gitleaks/Trivy/Semgrep, OneUI Lint, `>80%` JaCoCo gate, SonarQube `waitForQualityGate`, and CycloneDX SBOM |
| [`ci/jenkins/`](./jenkins/) | Hardened Jenkins Configuration-as-Code (`casc.yaml`: CSRF crumb enforcement, JNLP4-only, `allowAnonymousRead: false`), `plugins.txt`, and `Dockerfile.jenkins` |
| [`ci/semgrep/android-cicd-security.yml`](./semgrep/android-cicd-security.yml) | Custom Semgrep SAST rules for Android (`PendingIntent` mutability, `Intent` redirection, cleartext traffic) & GitHub Actions (`pull_request_target` PwnRequest) |
| [`ci/scripts/setup-sonarqube-quality-gate.sh`](./scripts/setup-sonarqube-quality-gate.sh) | Provisions the `Android-Zero-Vuln-80-Coverage` Quality Gate via SonarQube REST API |
| [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) | Least-privilege GitHub Actions CI & security workflow, SARIF upload, and build/report artifacts |
| [`.github/workflows/release.yml`](../.github/workflows/release.yml) | Tag (`v*`) & manual GitHub Release workflow publishing APK/AAB, mapping, SBOM, and SHA-256 checksums |
| [`.github/actions/setup-android/action.yml`](../.github/actions/setup-android/action.yml) | Shared composite action for JDK 21, Gradle, `mavenLocal` symlink, and Android SDK 37.1 setup |
| [`build.gradle.kts`](../build.gradle.kts) & [`app/build.gradle.kts`](../app/build.gradle.kts) | SonarQube scanner, CycloneDX 1.6 SBOM, R8 shrinking (`proguard-rules.pro`), Android/OneUI Lint SARIF, and JaCoCo `>= 0.80` verification rule |

---

## Quick Start Runbook

### 1. Run Quality Gates Locally (Lint + >80% JaCoCo Gate + CycloneDX SBOM + R8 Release)
```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME=$HOME/android-sdk

./gradlew --console=plain --no-configuration-cache \
  :app:lintDebug \
  :app:jacocoTestCoverageVerification \
  cyclonedxBom \
  :app:assembleDebug \
  :app:assembleRelease
```

### 2. Spin Up SonarQube + Jenkins Locally via Docker Compose v2
```bash
cp .env.example .env
# Edit .env with strong local passwords
docker compose up -d

# Once SonarQube is healthy at http://127.0.0.1:9000, generate an admin token and provision the >80% + 0-vuln gate:
SONAR_TOKEN=<your_token> ./ci/scripts/setup-sonarqube-quality-gate.sh

# Push analysis to local SonarQube and wait for Quality Gate:
SONAR_TOKEN=<your_token> ./gradlew sonar -Dsonar.host.url=http://127.0.0.1:9000 -Dsonar.qualitygate.wait=true
```

### 3. Hermetic Multi-Stage BuildKit Export (Zero Host Toolchain Needed)
```bash
docker buildx build \
  --build-context m2=$HOME/.m2/repository \
  --target artifacts \
  --output type=local,dest=./dist \
  .
```

### 4. GitHub Actions Secrets & Releases

Trigger a release by pushing a `v*` tag (for example `git tag v1.0.0 && git push origin v1.0.0`) or via **Actions → Release → Run workflow**.

Optional repository secrets:
- `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` — Sign the release APK and AAB. Without these, the release workflow publishes `-unsigned.apk`, `-unsigned.aab`, and an installable `-debug.apk`.
- `GH_USERNAME` / `GH_ACCESS_TOKEN` — GitHub PAT with `read:packages` scope if the default `GITHUB_TOKEN` cannot access `tribalfs` GitHub Packages (`oneui-design`, `sesl-androidx`, `sesl-material-components-android`).
- `SONAR_TOKEN` / `SONAR_HOST_URL` — Enable SonarQube analysis and Quality Gate verification in CI.

---

## Resume / CV Bullet Points & Interview Talking Points

### Ready-to-Use CV Bullets (Tailored to This Project)
- **Target CV Bullet (Verified)**: *Integrated automated security testing and static analysis with SonarQube into the CI pipeline, ensuring 100% of releases meet >80% code coverage (90.3% line / 88.5% instruction via JaCoCo) and zero critical vulnerabilities.*
- **CI/CD & Supply Chain Security**: *Built a multi-layered Android CI/CD security pipeline in Jenkins (JCasC) and GitHub Actions combining Gitleaks, Semgrep SAST, custom Samsung OneUI Lint (SARIF), CycloneDX 1.6 SBOM generation, and Trivy CVE/IaC gates.*
- **Container & Build Optimization**: *Engineered a 4-stage BuildKit Dockerfile (non-root UID 1001, locked apt/Gradle cache mounts, ephemeral BuildKit secret mounts, `FROM scratch` artifact export) and R8 release optimization shrinking APK size by 77% (22 MB → 5.1 MB).*

### Technical Deep-Dives for Interviews
1. **Why standard JaCoCo setups fail on AGP 9**: AGP 9.3 uses Built-in Kotlin 2.4 and outputs classes to `intermediates/built_in_kotlinc/<variant>/compile<Variant>Kotlin/classes` rather than legacy `tmp/kotlin-classes`. Our Gradle configuration binds JaCoCo & SonarQube directly to the AGP 9 bytecode tree and enforces `COVEREDRATIO >= 0.80` via `jacocoTestCoverageVerification`.
2. **Handling non-Maven-Central SDKs (`sesl.*` & `oneui-design`) in CI**: Solved Gradle 9's `~/.gradle/.m2` local repository resolution inside rootless containers using BuildKit named `--build-context m2=...` and `COPY --link --chown=1001:1001`.
3. **CI/CD & Mobile Attack Surface Hardening**: Enforced least-privilege `GITHUB_TOKEN` scopes (`contents: read`), eliminated GitHub Actions `${{ }}` script-injection sinks, hardened Jenkins JCasC CSRF crumbs/JNLP4 protocols, enforced `cleartextTrafficPermitted="false"` Network Security Config across API 26+, and scoped Android Cloud Backup rules exclusively to user preferences.
