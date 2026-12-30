/*
 * LD_PRELOAD shim for `apk` inside the proot guest.
 *
 * Android 15 (targetSdk 30+) SELinux neverallows hard links (`link`) for
 * untrusted_app processes, even inside app-private storage. apk-tools 3.x
 * relies on linkat() for its O_TMPFILE-backed atomic writes and for package
 * entries that are hard links, so `apk add` fails in the guest otherwise.
 *
 * This shim tries the real linkat() first and falls back to copying the file
 * (regular files; symlinks are followed) when SELinux denies the link.
 *
 * Keep the raw syscall helpers noinline: under proot, syscall argument
 * registers may not be preserved across a traced syscall, so callers must
 * reload saved values instead of reusing registers from the previous asm.
 *
 * Built freestanding (no libc dependency, raw syscalls) so one tiny .so works
 * with the guest's musl loader on both supported Android ABIs. Link with
 * 16 KB max page size so Android 15+ devices with 16 KB memory pages accept it:
 *
 *   gcc -shared -fPIC -nostdlib -Os -fno-stack-protector -fno-builtin \
 *       -Wl,-z,noexecstack -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 \
 *       -Wl,-soname,libpocket_apk_compat.so \
 *       -o libpocket_apk_compat.so apk_compat.c              # x86_64
 *   zig cc -target aarch64-linux-musl -shared -fPIC -nostdlib -Os \
 *       -fno-stack-protector -fno-builtin -Wl,-z,noexecstack \
 *       -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384 \
 *       -Wl,-soname,libpocket_apk_compat.so \
 *       -o libpocket_apk_compat.so apk_compat.c              # arm64-v8a
 *   zig cc -target arm-linux-musleabihf -mcpu=generic+v7a -marm -shared -fPIC \
 *       -nostdlib -Os -fno-stack-protector -fno-builtin -Wl,-z,noexecstack \
 *       -Wl,-soname,libpocket_apk_compat.so \
 *       -o libpocket_apk_compat.so apk_compat.c              # armeabi-v7a
 *   zig cc -target x86-linux-musl -mcpu=i586 -shared -fPIC -nostdlib -Os \
 *       -fno-stack-protector -fno-builtin -Wl,-z,noexecstack \
 *       -Wl,-soname,libpocket_apk_compat.so \
 *       -o libpocket_apk_compat.so apk_compat.c              # x86
 */

#if defined(__x86_64__)
#define SYS_read 0
#define SYS_write 1
#define SYS_close 3
#define SYS_fstat 5
#define SYS_fchmod 91
#define SYS_openat 257
#define SYS_unlinkat 263
#define SYS_linkat 265
#define STAT_MODE_OFFSET 24
#elif defined(__aarch64__)
#define SYS_read 63
#define SYS_write 64
#define SYS_close 57
#define SYS_fstat 80
#define SYS_fchmod 52
#define SYS_openat 56
#define SYS_unlinkat 35
#define SYS_linkat 37
#define STAT_MODE_OFFSET 16
#elif defined(__arm__)
#define SYS_read 3
#define SYS_write 4
#define SYS_close 6
#define SYS_fstat 197 /* fstat64 */
#define SYS_fchmod 94
#define SYS_openat 322
#define SYS_unlinkat 328
#define SYS_linkat 330
#define STAT_MODE_OFFSET 16
#elif defined(__i386__)
#define SYS_read 3
#define SYS_write 4
#define SYS_close 6
#define SYS_fstat 197 /* fstat64 */
#define SYS_fchmod 94
#define SYS_openat 295
#define SYS_unlinkat 301
#define SYS_linkat 303
#define STAT_MODE_OFFSET 16
#else
#error "unsupported architecture"
#endif

#define O_RDONLY 0
#define O_WRONLY 1
#define O_CREAT 0100
#define O_EXCL 0200
#define O_CLOEXEC 02000000

#define EPERM 1
#define EINTR 4
#define EACCES 13
#define EXDEV 18
#define ENOTSUP 95
#define EOPNOTSUPP 95
#define EFAULT 14

#define S_IFMT 0170000
#define S_IFREG 0100000

extern int *__errno_location(void);

#if defined(__x86_64__)
__attribute__((noinline))
static long raw1(long n, long a) {
    register long rax __asm__("rax") = n;
    register long rdi __asm__("rdi") = a;
    __asm__ volatile("syscall" : "+r"(rax), "+r"(rdi) : : "rcx", "r11", "memory");
    return rax;
}
__attribute__((noinline))
static long raw2(long n, long a, long b) {
    register long rax __asm__("rax") = n;
    register long rdi __asm__("rdi") = a;
    register long rsi __asm__("rsi") = b;
    __asm__ volatile("syscall" : "+r"(rax), "+r"(rdi), "+r"(rsi) : : "rcx", "r11", "memory");
    return rax;
}
__attribute__((noinline))
static long raw3(long n, long a, long b, long c) {
    register long rax __asm__("rax") = n;
    register long rdi __asm__("rdi") = a;
    register long rsi __asm__("rsi") = b;
    register long rdx __asm__("rdx") = c;
    __asm__ volatile("syscall" : "+r"(rax), "+r"(rdi), "+r"(rsi), "+r"(rdx) : : "rcx", "r11", "memory");
    return rax;
}
__attribute__((noinline))
static long raw4(long n, long a, long b, long c, long d) {
    register long rax __asm__("rax") = n;
    register long rdi __asm__("rdi") = a;
    register long rsi __asm__("rsi") = b;
    register long rdx __asm__("rdx") = c;
    register long r10 __asm__("r10") = d;
    __asm__ volatile("syscall" : "+r"(rax), "+r"(rdi), "+r"(rsi), "+r"(rdx), "+r"(r10)
                     : : "rcx", "r8", "r9", "r11", "memory");
    return rax;
}
__attribute__((noinline))
static long raw5(long n, long a, long b, long c, long d, long e) {
    register long rax __asm__("rax") = n;
    register long rdi __asm__("rdi") = a;
    register long rsi __asm__("rsi") = b;
    register long rdx __asm__("rdx") = c;
    register long r10 __asm__("r10") = d;
    register long r8 __asm__("r8") = e;
    __asm__ volatile("syscall" : "+r"(rax), "+r"(rdi), "+r"(rsi), "+r"(rdx), "+r"(r10), "+r"(r8)
                     : : "rcx", "r9", "r11", "memory");
    return rax;
}
#elif defined(__aarch64__)
__attribute__((noinline))
static long raw1(long n, long a) {
    register long x0 __asm__("x0") = a;
    register long x8 __asm__("x8") = n;
    __asm__ volatile("svc 0" : "+r"(x0) : "r"(x8) : "memory");
    return x0;
}
__attribute__((noinline))
static long raw2(long n, long a, long b) {
    register long x0 __asm__("x0") = a;
    register long x1 __asm__("x1") = b;
    register long x8 __asm__("x8") = n;
    __asm__ volatile("svc 0" : "+r"(x0), "+r"(x1) : "r"(x8) : "memory");
    return x0;
}
__attribute__((noinline))
static long raw3(long n, long a, long b, long c) {
    register long x0 __asm__("x0") = a;
    register long x1 __asm__("x1") = b;
    register long x2 __asm__("x2") = c;
    register long x8 __asm__("x8") = n;
    __asm__ volatile("svc 0" : "+r"(x0), "+r"(x1), "+r"(x2) : "r"(x8) : "memory");
    return x0;
}
__attribute__((noinline))
static long raw4(long n, long a, long b, long c, long d) {
    register long x0 __asm__("x0") = a;
    register long x1 __asm__("x1") = b;
    register long x2 __asm__("x2") = c;
    register long x3 __asm__("x3") = d;
    register long x8 __asm__("x8") = n;
    __asm__ volatile("svc 0" : "+r"(x0), "+r"(x1), "+r"(x2), "+r"(x3) : "r"(x8) : "memory");
    return x0;
}
__attribute__((noinline))
static long raw5(long n, long a, long b, long c, long d, long e) {
    register long x0 __asm__("x0") = a;
    register long x1 __asm__("x1") = b;
    register long x2 __asm__("x2") = c;
    register long x3 __asm__("x3") = d;
    register long x4 __asm__("x4") = e;
    register long x8 __asm__("x8") = n;
    __asm__ volatile("svc 0" : "+r"(x0), "+r"(x1), "+r"(x2), "+r"(x3), "+r"(x4)
                     : "r"(x8) : "memory");
    return x0;
}
#elif defined(__arm__)
__attribute__((noinline))
static long raw1(long n, long a) {
    register long r0 __asm__("r0") = a;
    register long r7 __asm__("r7") = n;
    __asm__ volatile("svc 0" : "+r"(r0) : "r"(r7) : "memory");
    return r0;
}
__attribute__((noinline))
static long raw2(long n, long a, long b) {
    register long r0 __asm__("r0") = a;
    register long r1 __asm__("r1") = b;
    register long r7 __asm__("r7") = n;
    __asm__ volatile("svc 0" : "+r"(r0), "+r"(r1) : "r"(r7) : "memory");
    return r0;
}
__attribute__((noinline))
static long raw3(long n, long a, long b, long c) {
    register long r0 __asm__("r0") = a;
    register long r1 __asm__("r1") = b;
    register long r2 __asm__("r2") = c;
    register long r7 __asm__("r7") = n;
    __asm__ volatile("svc 0" : "+r"(r0), "+r"(r1), "+r"(r2) : "r"(r7) : "memory");
    return r0;
}
__attribute__((noinline))
static long raw4(long n, long a, long b, long c, long d) {
    register long r0 __asm__("r0") = a;
    register long r1 __asm__("r1") = b;
    register long r2 __asm__("r2") = c;
    register long r3 __asm__("r3") = d;
    register long r7 __asm__("r7") = n;
    __asm__ volatile("svc 0" : "+r"(r0), "+r"(r1), "+r"(r2), "+r"(r3) : "r"(r7) : "memory");
    return r0;
}
__attribute__((noinline))
static long raw5(long n, long a, long b, long c, long d, long e) {
    register long r0 __asm__("r0") = a;
    register long r1 __asm__("r1") = b;
    register long r2 __asm__("r2") = c;
    register long r3 __asm__("r3") = d;
    register long r4 __asm__("r4") = e;
    register long r7 __asm__("r7") = n;
    __asm__ volatile("svc 0" : "+r"(r0), "+r"(r1), "+r"(r2), "+r"(r3), "+r"(r4)
                     : "r"(r7) : "memory");
    return r0;
}
#elif defined(__i386__)
__attribute__((noinline))
static long raw1(long n, long a) {
    long pair[2] = { n, a };
    long ret;
    __asm__ volatile(
        "pushl %%ebx\n\t"
        "movl 4(%%eax), %%ebx\n\t"
        "movl 0(%%eax), %%eax\n\t"
        "int $0x80\n\t"
        "popl %%ebx"
        : "=a"(ret)
        : "0"(pair)
        : "memory");
    return ret;
}
__attribute__((noinline))
static long raw2(long n, long a, long b) {
    long pair[2] = { n, a };
    long ret;
    __asm__ volatile(
        "pushl %%ebx\n\t"
        "movl 4(%%eax), %%ebx\n\t"
        "movl 0(%%eax), %%eax\n\t"
        "int $0x80\n\t"
        "popl %%ebx"
        : "=a"(ret), "+c"(b)
        : "0"(pair)
        : "memory");
    return ret;
}
__attribute__((noinline))
static long raw3(long n, long a, long b, long c) {
    long pair[2] = { n, a };
    long ret;
    __asm__ volatile(
        "pushl %%ebx\n\t"
        "movl 4(%%eax), %%ebx\n\t"
        "movl 0(%%eax), %%eax\n\t"
        "int $0x80\n\t"
        "popl %%ebx"
        : "=a"(ret), "+c"(b), "+d"(c)
        : "0"(pair)
        : "memory");
    return ret;
}
__attribute__((noinline))
static long raw4(long n, long a, long b, long c, long d) {
    long pair[2] = { n, a };
    long ret;
    __asm__ volatile(
        "pushl %%ebx\n\t"
        "movl 4(%%eax), %%ebx\n\t"
        "movl 0(%%eax), %%eax\n\t"
        "int $0x80\n\t"
        "popl %%ebx"
        : "=a"(ret), "+c"(b), "+d"(c), "+S"(d)
        : "0"(pair)
        : "memory");
    return ret;
}
__attribute__((noinline))
static long raw5(long n, long a, long b, long c, long d, long e) {
    long pair[2] = { n, a };
    long ret;
    __asm__ volatile(
        "pushl %%ebx\n\t"
        "movl 4(%%eax), %%ebx\n\t"
        "movl 0(%%eax), %%eax\n\t"
        "int $0x80\n\t"
        "popl %%ebx"
        : "=a"(ret), "+c"(b), "+d"(c), "+S"(d), "+D"(e)
        : "0"(pair)
        : "memory");
    return ret;
}
#endif

static int fail(long neg_errno) {
    *__errno_location() = (int)(-neg_errno);
    return -1;
}

__attribute__((visibility("default")))
int linkat(int olddirfd, const char *oldpath, int newdirfd, const char *newpath, int flags) {
    if (!oldpath || !newpath) return fail(-EFAULT);

    long r = raw5(SYS_linkat, olddirfd, (long)oldpath, newdirfd, (long)newpath, flags);
    if (r >= 0) return 0;
    if (r != -EPERM && r != -EACCES && r != -ENOTSUP && r != -EOPNOTSUPP && r != -EXDEV) {
        return fail(r);
    }

    long src = raw4(SYS_openat, olddirfd, (long)oldpath, O_RDONLY | O_CLOEXEC, 0);
    if (src < 0) return fail(src);

    unsigned char st[256] __attribute__((aligned(8)));
    long fr = raw2(SYS_fstat, src, (long)st);
    if (fr < 0) {
        raw1(SYS_close, src);
        return fail(fr);
    }
    unsigned int mode = *(unsigned int *)(st + STAT_MODE_OFFSET);
    if ((mode & S_IFMT) != S_IFREG) {
        raw1(SYS_close, src);
        return fail(-EPERM);
    }

    long dst = raw4(
        SYS_openat, newdirfd, (long)newpath,
        O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, mode & 07777
    );
    if (dst < 0) {
        raw1(SYS_close, src);
        return fail(dst);
    }

    char buf[16384];
    long err = 0;
    for (;;) {
        long n = raw3(SYS_read, src, (long)buf, sizeof(buf));
        if (n < 0) {
            if (n == -EINTR) continue;
            err = n;
            break;
        }
        if (n == 0) break;
        long off = 0;
        while (off < n) {
            long w = raw3(SYS_write, dst, (long)(buf + off), n - off);
            if (w < 0) {
                if (w == -EINTR) continue;
                err = w;
                break;
            }
            if (w == 0) {
                err = -EPERM;
                break;
            }
            off += w;
        }
        if (err) break;
    }

    if (!err) {
        long cr = raw2(SYS_fchmod, dst, (long)(mode & 07777));
        if (cr < 0) err = cr;
    }
    raw1(SYS_close, dst);
    raw1(SYS_close, src);
    if (err) {
        raw3(SYS_unlinkat, newdirfd, (long)newpath, 0);
        return fail(err);
    }
    return 0;
}
