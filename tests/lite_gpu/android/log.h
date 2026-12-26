// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <stdio.h>
#define __android_log_print(level, tag, ...) do { \
    fprintf(stderr, "%s: ", tag); fprintf(stderr, __VA_ARGS__); fputc('\n', stderr); \
} while (0)
