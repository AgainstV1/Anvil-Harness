# Build image for the Android side of the harness.
#
# Two jobs:
#   1. give `adb`, `apksigner` and an emulator a home, so install/screenshot/
#      logcat work locally
#   2. pin the exact JDK + SDK + NDK + Rust toolchain the app needs, so a build
#      that passes here passes on GitHub Actions
#
# Everything is pinned. Gradle version drift (AGP x Kotlin x Compose compiler)
# is the single biggest time sink in agentic Android work; do not "install at
# runtime".

FROM ubuntu:24.04

ARG ANDROID_SDK_ROOT=/opt/android-sdk
ARG CMDLINE_TOOLS_URL=https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
ARG PLATFORM=android-35
ARG BUILD_TOOLS=35.0.0
ARG NDK=27.0.12077973

ENV DEBIAN_FRONTEND=noninteractive \
    ANDROID_SDK_ROOT=${ANDROID_SDK_ROOT} \
    ANDROID_HOME=${ANDROID_SDK_ROOT} \
    CARGO_HOME=/opt/cargo \
    RUSTUP_HOME=/opt/rustup \
    PATH=/opt/cargo/bin:${ANDROID_SDK_ROOT}/cmdline-tools/latest/bin:${ANDROID_SDK_ROOT}/platform-tools:${ANDROID_SDK_ROOT}/emulator:${PATH}

RUN apt-get update && apt-get install -y --no-install-recommends \
        openjdk-21-jdk-headless \
        curl unzip git ca-certificates \
        build-essential pkg-config libssl-dev \
        libpulse0 libgl1 libglu1-mesa \
        python3 \
    && rm -rf /var/lib/apt/lists/*

# Android command-line tools
RUN mkdir -p ${ANDROID_SDK_ROOT}/cmdline-tools \
    && curl -fsSL -o /tmp/tools.zip ${CMDLINE_TOOLS_URL} \
    && unzip -q /tmp/tools.zip -d ${ANDROID_SDK_ROOT}/cmdline-tools \
    && mv ${ANDROID_SDK_ROOT}/cmdline-tools/cmdline-tools ${ANDROID_SDK_ROOT}/cmdline-tools/latest \
    && rm /tmp/tools.zip

# Accept licences once, then install a pinned toolchain.
RUN yes | sdkmanager --licenses > /dev/null \
    && sdkmanager --install \
        "platform-tools" \
        "platforms;${PLATFORM}" \
        "build-tools;${BUILD_TOOLS}" \
        "ndk;${NDK}" \
        "emulator" \
        "system-images;${PLATFORM};google_apis;x86_64" \
    && sdkmanager --update

# Rust + the Android targets Atelier-style Rust cores need.
RUN curl -fsSL https://sh.rustup.rs | sh -s -- -y --default-toolchain 1.88 --profile minimal \
    && rustup target add \
        aarch64-linux-android \
        armv7-linux-androideabi \
        x86_64-linux-android \
        i686-linux-android \
    && cargo install cargo-ndk --locked

# Pre-create an AVD so the agent can boot one deterministically.
RUN echo "no" | avdmanager create avd -n harness -k "system-images;${PLATFORM};google_apis;x86_64" -d pixel_6 || true

WORKDIR /work
CMD ["/bin/bash"]
