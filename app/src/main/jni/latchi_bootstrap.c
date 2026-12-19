// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 LATCHI contributors

#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>
#include <fcntl.h>
#include <string.h>
#include <errno.h>
#include <sys/types.h>
#include <sys/stat.h>
#include <dlfcn.h>

#define TAG "LATCHI_BOOTSTRAP"

typedef int (*pfn_log_print)(int prio, const char* tag, const char* fmt, ...);
static pfn_log_print g_log_print = NULL;

static void log_msg(int prio, const char* msg) {
    if (!g_log_print) {
        void* lib = dlopen("liblog.so", RTLD_NOW);
        if (lib) {
            g_log_print = (pfn_log_print)dlsym(lib, "__android_log_print");
        }
    }
    if (g_log_print) {
        g_log_print(prio, TAG, "%s", msg);
    }
}

JNIEXPORT jint JNICALL
Java_com_latchi_winpc_next_engine_NativeBootstrap_redirectStderr(
        JNIEnv* env, jclass clazz, jstring jLogPath) {
    if (!jLogPath) return -1;
    const char* path = (*env)->GetStringUTFChars(env, jLogPath, NULL);
    if (!path) return -2;

    // Flush any existing stdio buffers
    fflush(stderr);
    fflush(stdout);

    int fd = open(path, O_WRONLY | O_CREAT | O_TRUNC | O_SYNC, 0644);
    if (fd < 0) {
        char errbuf[256];
        snprintf(errbuf, sizeof(errbuf), "open('%s') failed: %s", path, strerror(errno));
        log_msg(6 /* ERROR */, errbuf);
        (*env)->ReleaseStringUTFChars(env, jLogPath, path);
        return -3;
    }

    if (dup2(fd, STDERR_FILENO) < 0) {
        char errbuf[256];
        snprintf(errbuf, sizeof(errbuf), "dup2(STDERR_FILENO) failed: %s", strerror(errno));
        log_msg(6 /* ERROR */, errbuf);
        close(fd);
        (*env)->ReleaseStringUTFChars(env, jLogPath, path);
        return -4;
    }

    dup2(fd, STDOUT_FILENO);

    if (fd != STDERR_FILENO && fd != STDOUT_FILENO) {
        close(fd);
    }

    // Force unbuffered I/O on stderr and stdout so all subsequent crash / exit(1) messages land on disk
    setvbuf(stderr, NULL, _IONBF, 0);
    setvbuf(stdout, NULL, _IONBF, 0);

    // Immediate verification write
    pid_t pid = getpid();
    char banner[256];
    int len = snprintf(banner, sizeof(banner),
                       "[LATCHI_BOOTSTRAP] Native stderr/stdout successfully redirected for PID %d to %s\n",
                       (int)pid, path);
    write(STDERR_FILENO, banner, len);
    fsync(STDERR_FILENO);

    log_msg(4 /* INFO */, banner);

    (*env)->ReleaseStringUTFChars(env, jLogPath, path);
    return 0;
}

JNIEXPORT jint JNICALL
Java_com_latchi_winpc_next_engine_NativeBootstrap_flushStderr(
        JNIEnv* env, jclass clazz) {
    fflush(stderr);
    fflush(stdout);
    fsync(STDERR_FILENO);
    fsync(STDOUT_FILENO);
    return 0;
}

JNIEXPORT jint JNICALL
Java_com_latchi_winpc_next_engine_NativeBootstrap_getPid(
        JNIEnv* env, jclass clazz) {
    return (jint)getpid();
}
