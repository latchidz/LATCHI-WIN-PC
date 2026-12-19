#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
mkdir -p /tmp/bootstrap_build
mkdir -p "$ROOT/app/src/main/jniLibs/arm64-v8a"

cat << 'C_EOF' > /tmp/bootstrap_build/stub_libc.c
#include <sys/types.h>
#include <stddef.h>
int open(const char* path, int flags, ...) { return 0; }
int dup2(int oldfd, int newfd) { return 0; }
int close(int fd) { return 0; }
int setvbuf(void* stream, char* buf, int mode, size_t size) { return 0; }
int fflush(void* stream) { return 0; }
int fsync(int fd) { return 0; }
ssize_t write(int fd, const void* buf, size_t count) { return 0; }
pid_t getpid(void) { return 0; }
int snprintf(char* str, size_t size, const char* format, ...) { return 0; }
char* strerror(int errnum) { return 0; }
void* dlopen(const char* filename, int flags) { return 0; }
void* dlsym(void* handle, const char* symbol) { return 0; }
void* stderr;
void* stdout;
C_EOF

aarch64-linux-gnu-gcc -shared -fPIC -Wl,-soname,libc.so -o /tmp/bootstrap_build/libc.so /tmp/bootstrap_build/stub_libc.c

aarch64-linux-gnu-gcc -shared -fPIC -O2 -nodefaultlibs \
  -Wl,-z,max-page-size=16384 \
  -Wl,--no-as-needed \
  -I/usr/lib/jvm/jdk-11/include -I/usr/lib/jvm/jdk-11/include/linux \
  -L/tmp/bootstrap_build -lc \
  -o "$ROOT/app/src/main/jniLibs/arm64-v8a/liblatchi_bootstrap.so" \
  "$ROOT/app/src/main/jni/latchi_bootstrap.c"

echo "liblatchi_bootstrap.so built successfully:"
ls -l "$ROOT/app/src/main/jniLibs/arm64-v8a/liblatchi_bootstrap.so"
readelf -d "$ROOT/app/src/main/jniLibs/arm64-v8a/liblatchi_bootstrap.so" | grep NEEDED
