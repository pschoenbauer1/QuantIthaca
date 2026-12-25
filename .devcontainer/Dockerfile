FROM mcr.microsoft.com/devcontainers/base:ubuntu-24.04

ARG NODE_VERSION=20

RUN apt-get update && apt-get install -y --no-install-recommends \
    python3 \
    python3-dev \
    python3-pip \
    python3-venv \
    clang \ 
    cmake \
    ninja-build \
    ripgrep \
    fd-find \
    jq \
    tree \
    less \
    zip \
    unzip \
    clangd \
    clang-format \
    clang-tidy \
    lldb \
    valgrind \
    pkg-config \
    ccache \
    && rm -rf /var/lib/apt/lists/*

COPY --from=ghcr.io/astral-sh/uv:latest /uv /uvx /usr/local/bin/

RUN curl -fsSL https://deb.nodesource.com/setup_${NODE_VERSION}.x | bash - \
    && apt-get install -y nodejs \
    && npm install -g @anthropic-ai/claude-code \
    && rm -rf /var/lib/apt/lists/*

RUN mkdir -p /home/vscode/.claude \
    && chown -R vscode:vscode /home/vscode/.claude

ENV ANDROID_HOME=/opt/android-sdk
ENV PATH="${PATH}:${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools"

RUN apt-get update && apt-get install -y --no-install-recommends \
    openjdk-21-jdk-headless rsync \
    && rm -rf /var/lib/apt/lists/*

RUN mkdir -p ${ANDROID_HOME}/cmdline-tools \
    && curl -fsSL -o /tmp/clt.zip https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip \
    && unzip -q /tmp/clt.zip -d ${ANDROID_HOME}/cmdline-tools \
    && mv ${ANDROID_HOME}/cmdline-tools/cmdline-tools ${ANDROID_HOME}/cmdline-tools/latest \
    && rm /tmp/clt.zip \
    && (yes | sdkmanager --licenses > /dev/null) \
    && sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0" \
    && chown -R vscode:vscode ${ANDROID_HOME}

# Java ignores HTTPS_PROXY, so Gradle needs the proxy set explicitly
RUN mkdir -p /home/vscode/.gradle \
    && printf 'systemProp.https.proxyHost=proxy\nsystemProp.https.proxyPort=3128\n' \
    > /home/vscode/.gradle/gradle.properties \
    && chown -R vscode:vscode /home/vscode/.gradle

USER vscode