# syntax=docker/dockerfile:1
# ==============================================================================
# Multi-Stage BuildKit Dockerfile — Countdown Clock Sale (Android)
# Stack: JDK 21 · Android SDK 37.1 · AGP 9.3.2 (Kotlin 2.4) · SESL/OneUI ·
#        JaCoCo (>80% gate) · SonarScanner · Trivy · Gitleaks · CycloneDX SBOM
# ==============================================================================

ARG TEMURIN_TAG=21.0.6_7-jdk-noble
ARG CMDLINE_TOOLS_VERSION=11076708
ARG TRIVY_VERSION=0.60.0
ARG GITLEAKS_VERSION=8.24.0
ARG SONAR_SCANNER_VERSION=7.0.2.4839

# ------------------------------------------------------------------------------
# Stage 1: sdk-base — Pinned JDK 21 + Android SDK (API 36 & 37.1 for OneUI 8)
# ------------------------------------------------------------------------------
FROM eclipse-temurin:${TEMURIN_TAG} AS sdk-base

WORKDIR /opt

ENV DEBIAN_FRONTEND=noninteractive \
    ANDROID_HOME=/opt/android-sdk \
    ANDROID_SDK_ROOT=/opt/android-sdk \
    PATH="/opt/android-sdk/cmdline-tools/latest/bin:/opt/android-sdk/platform-tools:${PATH}"

RUN --mount=type=cache,target=/var/cache/apt,sharing=locked \
    --mount=type=cache,target=/var/lib/apt,sharing=locked \
    apt-get update && apt-get install -y --no-install-recommends \
    ca-certificates \
    curl \
    git \
    jq \
    unzip \
    xz-utils

ARG CMDLINE_TOOLS_VERSION
RUN mkdir -p "${ANDROID_HOME}/cmdline-tools" && \
    curl -fsSL "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_VERSION}_latest.zip" \
    -o /tmp/cmdtools.zip && \
    unzip -q /tmp/cmdtools.zip -d "${ANDROID_HOME}/cmdline-tools" && \
    mv "${ANDROID_HOME}/cmdline-tools/cmdline-tools" "${ANDROID_HOME}/cmdline-tools/latest" && \
    rm -f /tmp/cmdtools.zip && \
    yes | sdkmanager --licenses >/dev/null && \
    sdkmanager --install \
    "platform-tools" \
    "build-tools;37.0.0" \
    "platforms;android-36" \
    "platforms;android-37.1"

# ------------------------------------------------------------------------------
# ------------------------------------------------------------------------------
FROM sdk-base AS ci-runner

ARG TRIVY_VERSION
ARG GITLEAKS_VERSION
ARG SONAR_SCANNER_VERSION

LABEL org.opencontainers.image.title="flash-sale-clock-ci-runner" \
    org.opencontainers.image.description="Non-root Android 37.1 + Samsung OneUI/SESL CI & security runner" \
    org.opencontainers.image.licenses="Apache-2.0" \
    org.opencontainers.image.source="https://github.com/mcpengu1/countdownclocksale"

RUN curl -fsSL "https://github.com/aquasecurity/trivy/releases/download/v${TRIVY_VERSION}/trivy_${TRIVY_VERSION}_Linux-64bit.tar.gz" \
    | tar -xz -C /usr/local/bin trivy && \
    curl -fsSL "https://github.com/gitleaks/gitleaks/releases/download/v${GITLEAKS_VERSION}/gitleaks_${GITLEAKS_VERSION}_linux_x64.tar.gz" \
    | tar -xz -C /usr/local/bin gitleaks && \
    curl -fsSL "https://binaries.sonarsource.com/Distribution/sonar-scanner-cli/sonar-scanner-cli-${SONAR_SCANNER_VERSION}-linux-x64.zip" \
    -o /tmp/sonar.zip && \
    unzip -q /tmp/sonar.zip -d /opt && \
    ln -s "/opt/sonar-scanner-${SONAR_SCANNER_VERSION}-linux-x64/bin/sonar-scanner" /usr/local/bin/sonar-scanner && \
    rm -f /tmp/sonar.zip

# Dedicated non-root user & group (UID/GID 1001) + Gradle 9 mavenLocal symlink
RUN groupadd --system --gid 1001 cigroup && \
    useradd --system --uid 1001 --gid cigroup --create-home --home-dir /home/ciuser ciuser && \
    mkdir -p /home/ciuser/.m2/repository /home/ciuser/.gradle /workspace && \
    ln -s /home/ciuser/.m2 /home/ciuser/.gradle/.m2 && \
    chown -R 1001:1001 /home/ciuser /workspace "${ANDROID_HOME}"

WORKDIR /workspace
USER ciuser

CMD ["bash"]

# ------------------------------------------------------------------------------
# Stage 3: verify-and-build — Cached Gradle build, Lint, >80% JaCoCo & SBOM gate
# Pass prebuilt SESL/OneUI mavenLocal via `--build-context m2=~/.m2/repository`
# ------------------------------------------------------------------------------
FROM scratch AS m2
FROM ci-runner AS verify-and-build

COPY --link --chown=1001:1001 --from=m2 / /home/ciuser/.m2/repository/

# Copy Gradle wrapper & dependency manifests first for maximum layer-cache reuse
COPY --link --chown=1001:1001 gradlew gradle.properties settings.gradle.kts build.gradle.kts ./
COPY --link --chown=1001:1001 gradle/ ./gradle/
COPY --link --chown=1001:1001 app/build.gradle.kts app/proguard-rules.pro ./app/

# Copy application & test sources
COPY --link --chown=1001:1001 app/src/ ./app/src/

# Run full quality gate: Lint (SARIF/XML), Unit Tests, >80% JaCoCo gate, CycloneDX SBOM, APK build
# Optional release keystore secret is mounted ephemeral via BuildKit (`--secret id=keystore,src=...`)
RUN --mount=type=cache,target=/home/ciuser/.gradle/caches,uid=1001,gid=1001 \
    --mount=type=cache,target=/home/ciuser/.gradle/wrapper,uid=1001,gid=1001 \
    --mount=type=secret,id=keystore_props,target=/run/secrets/keystore_props,uid=1001,required=false \
    ./gradlew --console=plain --no-configuration-cache \
    :app:lintDebug \
    :app:jacocoTestCoverageVerification \
    cyclonedxBom \
    :app:assembleDebug \
    :app:assembleRelease && \
    mkdir -p /workspace/out && \
    cp app/build/outputs/apk/debug/app-debug.apk /workspace/out/ && \
    cp app/build/outputs/apk/release/app-release-unsigned.apk /workspace/out/ && \
    cp app/build/reports/lint-results-debug.sarif /workspace/out/ && \
    cp app/build/reports/lint-results-debug.xml /workspace/out/ && \
    cp app/build/reports/jacoco/jacocoTestReport/jacocoTestReport.xml /workspace/out/ && \
    cp build/reports/sbom-cyclonedx.json /workspace/out/ && \
    sha256sum /workspace/out/*.apk > /workspace/out/SHA256SUMS

# ------------------------------------------------------------------------------
# Stage 4: artifacts — Zero-OS scratch export (`--target artifacts --output ./dist`)
# ------------------------------------------------------------------------------
FROM scratch AS artifacts
COPY --link --from=verify-and-build /workspace/out/ /
