/*
 * touch-remap — fix Note 3 touch coordinates for the portrait GSI, fix
 * multi-touch slot/BTN_TOUCH tracking, and reject palm touches while the
 * Wacom stylus is in range.
 *
 * The cyttsp5_mt device reports raw landscape coordinates with Axes X 0..1871,
 * Y 0..1403. On the GSI InputReader sees a portrait display (1404x1872,
 * orientation 0), so we grab the real device and feed a uinput touchscreen
 * with raw 1404x1872 axes:
 *
 *     x_logical = 1403 - raw_y
 *     y_logical = raw_x
 *
 * This matches the CCW rotation used by the EPD sink. Root required.
 *
 * Fixes over the original version:
 *   - Per-slot active contact bitmask instead of a single touch_active flag
 *     (lifting one finger/palm no longer emits BTN_TOUCH=0 while another
 *     slot is still down).
 *   - 192-event output buffer and 64-event packet buffer so multi-touch/palm
 *     SYN_REPORT packets never silently drop TRACKING_ID=-1 or SYN_REPORT.
 *   - Non-grabbing listener on uinput "wacom_pen_rot": suppresses new palm
 *     contacts and cleanly releases active ones while the pen is hovering or
 *     touching (plus a 250 ms grace window after pen leaves proximity).
 */
typedef unsigned char u8;
typedef unsigned short u16;
typedef unsigned int u32;
typedef signed int s32;
typedef unsigned long long u64;
typedef long s64;

static long sys6(long n, long a0, long a1, long a2, long a3, long a4, long a5) {
    register long x0 __asm__("x0") = a0;
    register long x1 __asm__("x1") = a1;
    register long x2 __asm__("x2") = a2;
    register long x3 __asm__("x3") = a3;
    register long x4 __asm__("x4") = a4;
    register long x5 __asm__("x5") = a5;
    register long x8 __asm__("x8") = n;
    __asm__ volatile("svc #0"
                     : "+r"(x0)
                     : "r"(x1), "r"(x2), "r"(x3), "r"(x4), "r"(x5), "r"(x8)
                     : "memory");
    return x0;
}

#define SYS_ioctl 29
#define SYS_openat 56
#define SYS_close 57
#define SYS_read 63
#define SYS_write 64
#define SYS_ppoll 73
#define SYS_exit 93
#define SYS_clock_gettime 113

#define AT_FDCWD (-100)
#define O_RDONLY 0
#define O_WRONLY 1
#define O_NONBLOCK 04000
#define CLOCK_MONOTONIC 1

#define POLLIN 0x001
#define POLLERR 0x008
#define POLLHUP 0x010
#define POLLNVAL 0x020

static long sys_openat(const char *p, long flags) {
    return sys6(SYS_openat, AT_FDCWD, (long)p, flags, 0, 0, 0);
}
static long sys_close(long fd) {
    return sys6(SYS_close, fd, 0, 0, 0, 0, 0);
}
static long sys_read(long fd, void *buf, u64 len) {
    return sys6(SYS_read, fd, (long)buf, len, 0, 0, 0);
}
static long sys_write(long fd, const void *buf, u64 len) {
    return sys6(SYS_write, fd, (long)buf, len, 0, 0, 0);
}
static long sys_ioctl(long fd, long req, long arg) {
    return sys6(SYS_ioctl, fd, req, arg, 0, 0, 0);
}
static void sys_exit(long code) {
    sys6(SYS_exit, code, 0, 0, 0, 0, 0);
    for (;;) {}
}

struct timespec_k {
    s64 tv_sec;
    s64 tv_nsec;
};

struct pollfd_k {
    s32 fd;
    short events;
    short revents;
};

static s64 now_ms(void) {
    struct timespec_k ts;
    ts.tv_sec = 0;
    ts.tv_nsec = 0;
    sys6(SYS_clock_gettime, CLOCK_MONOTONIC, (long)&ts, 0, 0, 0, 0);
    return ts.tv_sec * 1000LL + ts.tv_nsec / 1000000LL;
}

static u64 slen(const char *s) {
    u64 n = 0;
    while (s[n]) n++;
    return n;
}
static int seq(const char *a, const char *b) {
    while (*a && *b) {
        if (*a != *b) return 0;
        a++;
        b++;
    }
    return *a == *b;
}
static void puts(const char *s) { sys_write(1, s, slen(s)); }
static void putdec(long v) {
    char buf[24];
    int n = 0;
    unsigned long u;
    if (v < 0) { buf[n++] = '-'; u = (unsigned long)(-v); }
    else u = (unsigned long)v;
    char tmp[24];
    int t = 0;
    if (u == 0) tmp[t++] = '0';
    while (u) { tmp[t++] = (char)('0' + (u % 10)); u /= 10; }
    while (t) buf[n++] = tmp[--t];
    sys_write(1, buf, (u64)n);
}
static void putkv(const char *k, long v) { puts(k); putdec(v); puts("\n"); }

/* linux/input.h values */
#define EV_SYN 0
#define EV_KEY 1
#define EV_ABS 3
#define SYN_REPORT 0
#define BTN_TOOL_PEN 0x140
#define BTN_TOOL_RUBBER 0x141
#define BTN_TOOL_BRUSH 0x142
#define BTN_TOOL_PENCIL 0x143
#define BTN_TOOL_AIRBRUSH 0x144
#define BTN_TOUCH 0x14a
#define ABS_MT_SLOT 0x2f
#define ABS_MT_TOUCH_MAJOR 0x30
#define ABS_MT_TOUCH_MINOR 0x31
#define ABS_MT_WIDTH_MAJOR 0x32
#define ABS_MT_WIDTH_MINOR 0x33
#define ABS_MT_ORIENTATION 0x34
#define ABS_MT_POSITION_X 0x35
#define ABS_MT_POSITION_Y 0x36
#define ABS_MT_TOOL_TYPE 0x37
#define ABS_MT_TRACKING_ID 0x39
#define ABS_MT_PRESSURE 0x3a
#define ABS_MT_DISTANCE 0x3b

#define INPUT_PROP_DIRECT 1

#define EVIOCGRAB 0x40044590UL
#define UI_SET_EVBIT 0x40045564UL
#define UI_SET_KEYBIT 0x40045565UL
#define UI_SET_ABSBIT 0x40045567UL
#define UI_SET_PROPBIT 0x4004556eUL
#define UI_DEV_CREATE 0x5501UL

#define ABS_CNT 64
#define MAX_SLOTS 32
#define MAX_PKT 64
#define MAX_OUT 192
#define PALM_GRACE_MS 250LL

struct input_event {
    u64 sec;
    u64 usec;
    u16 type;
    u16 code;
    s32 value;
};

struct uinput_user_dev {
    char name[80];
    u16 bustype, vendor, product, version;
    u32 ff_effects_max;
    s32 absmax[ABS_CNT];
    s32 absmin[ABS_CNT];
    s32 absfuzz[ABS_CNT];
    s32 absflat[ABS_CNT];
};

static struct input_event outbuf[MAX_OUT];
static int outn = 0;

static void emit(u16 type, u16 code, s32 value) {
    if (outn >= MAX_OUT) return;
    outbuf[outn].sec = 0;
    outbuf[outn].usec = 0;
    outbuf[outn].type = type;
    outbuf[outn].code = code;
    outbuf[outn].value = value;
    outn++;
}

static void flush(long fd) {
    if (outn == 0) return;
    sys_write(fd, outbuf, (u64)outn * sizeof(struct input_event));
    outn = 0;
}

static void set_absmax(struct uinput_user_dev *dev, int code, s32 max) {
    dev->absmax[code] = max;
}

static int clamp(int v, int lo, int hi) {
    if (v < lo) return lo;
    if (v > hi) return hi;
    return v;
}

static void format_event_path(char *dst, const char *prefix, int idx, const char *suffix) {
    int p = 0;
    for (int i = 0; prefix[i]; i++) dst[p++] = prefix[i];
    if (idx >= 10) dst[p++] = (char)('0' + (idx / 10));
    dst[p++] = (char)('0' + (idx % 10));
    for (int i = 0; suffix[i]; i++) dst[p++] = suffix[i];
    dst[p] = 0;
}

static long open_input_by_name(const char *wanted) {
    char path[80];
    char name[64];
    for (int i = 0; i < 32; i++) {
        format_event_path(path, "/sys/class/input/event", i, "/device/name");
        long nfd = sys_openat(path, O_RDONLY);
        if (nfd < 0) continue;
        long n = sys_read(nfd, name, sizeof(name) - 1);
        sys_close(nfd);
        if (n <= 0) continue;
        while (n > 0 && (name[n - 1] == '\n' || name[n - 1] == '\r')) n--;
        name[n] = 0;
        if (seq(name, wanted)) {
            format_event_path(path, "/dev/input/event", i, "");
            return sys_openat(path, O_RDONLY | O_NONBLOCK);
        }
    }
    return -1;
}

static void release_all_fwd(long ufd, u32 *fwd_slots, int *btn_down, int *last_emitted_slot) {
    if (*fwd_slots == 0 && !*btn_down) return;
    for (int s = 0; s < MAX_SLOTS; s++) {
        if ((*fwd_slots & (1u << s)) == 0) continue;
        if (*last_emitted_slot != s) {
            emit(EV_ABS, ABS_MT_SLOT, s);
            *last_emitted_slot = s;
        }
        emit(EV_ABS, ABS_MT_TRACKING_ID, -1);
    }
    *fwd_slots = 0;
    if (*btn_down) {
        *btn_down = 0;
        emit(EV_KEY, BTN_TOUCH, 0);
    }
    emit(EV_SYN, SYN_REPORT, 0);
    flush(ufd);
}

void _start(void) {
    puts("touch-remap start\n");
    long ufd = sys_openat("/dev/uinput", O_WRONLY);
    if (ufd < 0) { putkv("open /dev/uinput errno=", -ufd); sys_exit(1); }

    sys_ioctl(ufd, UI_SET_EVBIT, EV_SYN);
    sys_ioctl(ufd, UI_SET_EVBIT, EV_KEY);
    sys_ioctl(ufd, UI_SET_EVBIT, EV_ABS);
    sys_ioctl(ufd, UI_SET_KEYBIT, BTN_TOUCH);
    sys_ioctl(ufd, UI_SET_PROPBIT, INPUT_PROP_DIRECT);

    int abs_codes[] = {
        ABS_MT_SLOT, ABS_MT_TOUCH_MAJOR, ABS_MT_TOUCH_MINOR,
        ABS_MT_WIDTH_MAJOR, ABS_MT_WIDTH_MINOR, ABS_MT_ORIENTATION,
        ABS_MT_POSITION_X, ABS_MT_POSITION_Y, ABS_MT_TOOL_TYPE,
        ABS_MT_TRACKING_ID, ABS_MT_PRESSURE, ABS_MT_DISTANCE
    };
    for (unsigned i = 0; i < sizeof(abs_codes) / sizeof(abs_codes[0]); i++)
        sys_ioctl(ufd, UI_SET_ABSBIT, abs_codes[i]);

    static struct uinput_user_dev dev;
    for (u64 i = 0; i < sizeof(dev); i++) ((u8 *)&dev)[i] = 0;
    const char *name = "cyttsp5_mt_rot";
    for (int i = 0; i < 79 && name[i]; i++) dev.name[i] = name[i];
    dev.bustype = 0x18; /* BUS_I2C */
    dev.vendor = 0x0001;
    dev.product = 0x0001;
    dev.version = 1;

    set_absmax(&dev, ABS_MT_SLOT, MAX_SLOTS - 1);
    set_absmax(&dev, ABS_MT_TOUCH_MAJOR, 255);
    set_absmax(&dev, ABS_MT_TOUCH_MINOR, 255);
    set_absmax(&dev, ABS_MT_WIDTH_MAJOR, 255);
    set_absmax(&dev, ABS_MT_WIDTH_MINOR, 255);
    dev.absmin[ABS_MT_ORIENTATION] = -127;
    dev.absmax[ABS_MT_ORIENTATION] = 127;
    dev.absmax[ABS_MT_POSITION_X] = 1403;
    dev.absmax[ABS_MT_POSITION_Y] = 1871;
    dev.absmax[ABS_MT_TOOL_TYPE] = 1;
    dev.absmax[ABS_MT_TRACKING_ID] = 65535;
    dev.absmax[ABS_MT_PRESSURE] = 255;
    dev.absmax[ABS_MT_DISTANCE] = 255;

    long wr = sys_write(ufd, &dev, sizeof(dev));
    putkv("uinput write=", wr);
    long cr = sys_ioctl(ufd, UI_DEV_CREATE, 0);
    putkv("UI_DEV_CREATE ret=", cr);
    if (cr < 0) sys_exit(2);

    long evfd = sys_openat("/dev/input/event1", O_RDONLY | O_NONBLOCK);
    if (evfd < 0) { putkv("open event1 errno=", -evfd); sys_exit(3); }
    long gr = sys_ioctl(evfd, EVIOCGRAB, 1);
    putkv("EVIOCGRAB ret=", gr);
    if (gr < 0) sys_exit(4);

    long penfd = open_input_by_name("wacom_pen_rot");
    putkv("palm penfd=", penfd);
    s64 last_pen_retry_ms = now_ms();
    puts("remapping touch\n");

    u32 raw_slots = 0;
    u32 fwd_slots = 0;
    u32 suppress_slots = 0;
    int cur_slot = 0;
    int pkt_start_slot = 0;
    int last_emitted_slot = -1;
    int btn_down = 0;

    int pen_tool_pen = 0;
    int pen_tool_rubber = 0;
    int pen_tool_brush = 0;
    int pen_tool_pencil = 0;
    int pen_tool_airbrush = 0;
    int pen_touch = 0;
    int pen_in_range = 0;
    s64 last_pen_ms = -10000LL;

    static struct input_event pkt[MAX_PKT];
    int pktn = 0;

    for (;;) {
        if (penfd < 0) {
            s64 t = now_ms();
            if (t - last_pen_retry_ms >= 1000LL) {
                last_pen_retry_ms = t;
                penfd = open_input_by_name("wacom_pen_rot");
                if (penfd >= 0) putkv("palm penfd=", penfd);
            }
        }

        struct pollfd_k pfds[2];
        int np = 1;
        pfds[0].fd = (s32)evfd;
        pfds[0].events = POLLIN;
        pfds[0].revents = 0;
        if (penfd >= 0) {
            pfds[1].fd = (s32)penfd;
            pfds[1].events = POLLIN;
            pfds[1].revents = 0;
            np = 2;
        }
        struct timespec_k to;
        to.tv_sec = 1;
        to.tv_nsec = 0;
        long pr = sys6(SYS_ppoll, (long)pfds, np, (penfd < 0) ? (long)&to : 0, 0, 0, 0);
        if (pr <= 0) continue;

        /* Process stylus proximity FIRST so palm contacts arriving in the same
         * wakeup are rejected immediately. */
        if (np == 2 && (pfds[1].revents & (POLLERR | POLLHUP | POLLNVAL))) {
            sys_close(penfd);
            penfd = -1;
            pen_tool_pen = pen_tool_rubber = pen_tool_brush = 0;
            pen_tool_pencil = pen_tool_airbrush = pen_touch = 0;
            pen_in_range = 0;
            last_pen_retry_ms = now_ms();
        } else if (np == 2 && (pfds[1].revents & POLLIN)) {
            struct input_event pevs[32];
            for (;;) {
                long nr = sys_read(penfd, pevs, sizeof(pevs));
                if (nr <= 0) break;
                int cnt = (int)(nr / (long)sizeof(pevs[0]));
                for (int i = 0; i < cnt; i++) {
                    if (pevs[i].type == EV_KEY) {
                        int v = pevs[i].value != 0;
                        if (pevs[i].code == BTN_TOOL_PEN) pen_tool_pen = v;
                        else if (pevs[i].code == BTN_TOOL_RUBBER) pen_tool_rubber = v;
                        else if (pevs[i].code == BTN_TOOL_BRUSH) pen_tool_brush = v;
                        else if (pevs[i].code == BTN_TOOL_PENCIL) pen_tool_pencil = v;
                        else if (pevs[i].code == BTN_TOOL_AIRBRUSH) pen_tool_airbrush = v;
                        else if (pevs[i].code == BTN_TOUCH) pen_touch = v;
                    }
                    int now_in = pen_tool_pen || pen_tool_rubber || pen_tool_brush ||
                                 pen_tool_pencil || pen_tool_airbrush || pen_touch;
                    if (now_in || pen_in_range) {
                        last_pen_ms = now_ms();
                    }
                    pen_in_range = now_in;
                }
            }
            if (pen_in_range && (fwd_slots != 0 || btn_down)) {
                suppress_slots |= raw_slots;
                release_all_fwd(ufd, &fwd_slots, &btn_down, &last_emitted_slot);
            }
        }

        if (!(pfds[0].revents & POLLIN)) continue;

        struct input_event tevs[32];
        for (;;) {
            long nr = sys_read(evfd, tevs, sizeof(tevs));
            if (nr <= 0) break;
            int cnt = (int)(nr / (long)sizeof(tevs[0]));
            for (int i = 0; i < cnt; i++) {
                struct input_event ev = tevs[i];
                if (ev.type == EV_ABS) {
                    if (ev.code == ABS_MT_SLOT) {
                        cur_slot = clamp(ev.value, 0, MAX_SLOTS - 1);
                    } else if (ev.code == ABS_MT_TRACKING_ID) {
                        if (ev.value != -1) raw_slots |= (1u << cur_slot);
                        else raw_slots &= ~(1u << cur_slot);
                    }
                    if (pktn < MAX_PKT) pkt[pktn++] = ev;
                } else if (ev.type == EV_SYN && ev.code == SYN_REPORT) {
                    s64 tnow = now_ms();
                    int palm_block = pen_in_range || (tnow - last_pen_ms < PALM_GRACE_MS);
                    if (palm_block) {
                        suppress_slots |= raw_slots;
                        release_all_fwd(ufd, &fwd_slots, &btn_down, &last_emitted_slot);
                    } else {
                        int s = pkt_start_slot;
                        for (int j = 0; j < pktn; j++) {
                            struct input_event pe = pkt[j];
                            if (pe.code == ABS_MT_SLOT) {
                                s = clamp(pe.value, 0, MAX_SLOTS - 1);
                                continue;
                            }
                            if (suppress_slots & (1u << s)) continue;
                            if (last_emitted_slot != s) {
                                emit(EV_ABS, ABS_MT_SLOT, s);
                                last_emitted_slot = s;
                            }
                            if (pe.code == ABS_MT_POSITION_X) {
                                emit(EV_ABS, ABS_MT_POSITION_Y, clamp(pe.value, 0, 1871));
                            } else if (pe.code == ABS_MT_POSITION_Y) {
                                emit(EV_ABS, ABS_MT_POSITION_X, clamp(1403 - pe.value, 0, 1403));
                            } else if (pe.code == ABS_MT_TRACKING_ID) {
                                if (pe.value != -1) fwd_slots |= (1u << s);
                                else fwd_slots &= ~(1u << s);
                                emit(EV_ABS, ABS_MT_TRACKING_ID, pe.value);
                            } else if (pe.code == ABS_MT_TOUCH_MAJOR ||
                                       pe.code == ABS_MT_TOUCH_MINOR ||
                                       pe.code == ABS_MT_WIDTH_MAJOR ||
                                       pe.code == ABS_MT_WIDTH_MINOR ||
                                       pe.code == ABS_MT_ORIENTATION ||
                                       pe.code == ABS_MT_TOOL_TYPE ||
                                       pe.code == ABS_MT_PRESSURE ||
                                       pe.code == ABS_MT_DISTANCE) {
                                emit(EV_ABS, pe.code, pe.value);
                            }
                        }
                        int any_fwd = (fwd_slots != 0);
                        if (any_fwd != btn_down) {
                            btn_down = any_fwd;
                            emit(EV_KEY, BTN_TOUCH, btn_down);
                        }
                        if (outn > 0) {
                            emit(EV_SYN, SYN_REPORT, 0);
                            flush(ufd);
                        }
                    }
                    /* Clear lifted contacts from suppress_slots only AFTER
                     * replaying pkt[], so the lift of a suppressed palm is
                     * swallowed cleanly and the next finger down is allowed. */
                    suppress_slots &= raw_slots;
                    pktn = 0;
                    pkt_start_slot = cur_slot;
                }
            }
        }
    }
}
