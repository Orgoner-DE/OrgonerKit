// HDMI-Eingang (USB-Video, UVC) ohne Root: Android oeffnet das Geraet, hier laufen Aushandlung und Bilddaten.
// Es wird immer nur das neueste Bild behalten, damit nichts hinterherhinkt.
#include <errno.h>
#include <libusb.h>
#include <libuvc/libuvc.h>
#include <utlist.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#ifndef DBUVC_TEST
#include <jni.h>
#endif
typedef struct { int w, h, fps, mjpeg; } dbmode;
typedef struct { libusb_context *usb; uvc_context_t *uvc; uvc_device_handle_t *dev; pthread_t th; int th_ok; atomic_int stop; pthread_mutex_t mx; pthread_cond_t cv; uint8_t *buf; size_t len, cap; uint64_t seq, taken; dbmode mode; } dbcam;

static void *events(void *p) { dbcam *c = p; while (!atomic_load(&c->stop)) { struct timeval tv = { 0, 200000 }; libusb_handle_events_timeout_completed(c->usb, &tv, NULL); } return NULL; }
static void on_frame(uvc_frame_t *f, void *p) {
  dbcam *c = p; if (!f || !f->data || f->data_bytes < 64 || f->data_bytes > (64u << 20)) return;
  if (c->mode.mjpeg) { const uint8_t *d = f->data; if (d[0] != 0xFF || d[1] != 0xD8) return; } else if (f->data_bytes < (size_t)c->mode.w * c->mode.h * 2) return; // unvollstaendig
  pthread_mutex_lock(&c->mx); if (c->cap < f->data_bytes) { uint8_t *n = realloc(c->buf, f->data_bytes + (f->data_bytes >> 1)); if (!n) { pthread_mutex_unlock(&c->mx); return; } c->buf = n; c->cap = f->data_bytes + (f->data_bytes >> 1); }
  memcpy(c->buf, f->data, f->data_bytes); c->len = f->data_bytes; c->seq++; pthread_cond_signal(&c->cv); pthread_mutex_unlock(&c->mx);
}
/** Bildrate, die am naechsten an 30 liegt (ab 24), sonst die hoechste. */
static int best_fps(const uvc_frame_desc_t *f) {
  int lo = 0, hi = 0; if (f->intervals) for (const uint32_t *i = f->intervals; *i; i++) { int v = (int)((10000000 + *i / 2) / *i); if (v >= 24 && (!lo || abs(v - 30) < abs(lo - 30))) lo = v; if (v > hi) hi = v; } else if (f->dwMinFrameInterval) { hi = (int)(10000000 / f->dwMinFrameInterval); if (hi >= 30) lo = 30; } return lo ? lo : hi;
}
static long rate_mode(const dbmode *m) { long area = (long)m->w * m->h / 1000; if (area > 2100) area = 2100 - area / 4; return area + (m->fps >= 24 ? 3000 : m->fps * 60) + (m->mjpeg ? 1000 : 0); }
static dbmode pick_mode(const uvc_format_desc_t *fm) {
  dbmode best = { 0, 0, 0, 0 }; long top = -1; for (; fm; fm = fm->next) { int mj = fm->bDescriptorSubtype == UVC_VS_FORMAT_MJPEG; if (!mj && !(fm->bDescriptorSubtype == UVC_VS_FORMAT_UNCOMPRESSED && !memcmp(fm->fourccFormat, "YUY2", 4))) continue; const uvc_frame_desc_t *f; DL_FOREACH(fm->frame_descs, f) { dbmode m = { f->wWidth, f->wHeight, best_fps(f), mj }; if (m.w < 16 || m.h < 16 || m.w > 4096 || m.h > 4096 || !m.fps) continue; long r = rate_mode(&m); if (r > top) { top = r; best = m; } } } return best;
}
static void db_close(dbcam *c) {
  if (!c) return;
  if (c->dev) uvc_close(c->dev); // braucht den Ereignis-Faden noch
  atomic_store(&c->stop, 1);
  if (c->th_ok) { libusb_interrupt_event_handler(c->usb); pthread_join(c->th, NULL); }
  if (c->uvc) uvc_exit(c->uvc);
  if (c->usb) libusb_exit(c->usb);
  pthread_mutex_destroy(&c->mx); pthread_cond_destroy(&c->cv); free(c->buf); free(c);
}
/** Rueckgabe: Kamera oder NULL; *err: 1 = kein Zugriff, 2 = kein brauchbares Format, 3 = Start abgelehnt */
static dbcam *db_open(int fd, int *err) {
  dbcam *c = calloc(1, sizeof *c); *err = 1; if (!c) return NULL; pthread_mutex_init(&c->mx, NULL); pthread_cond_init(&c->cv, NULL);
  libusb_set_option(NULL, LIBUSB_OPTION_NO_DEVICE_DISCOVERY, NULL); if (libusb_init(&c->usb)) { c->usb = NULL; db_close(c); return NULL; } if (uvc_init(&c->uvc, c->usb)) { c->uvc = NULL; db_close(c); return NULL; }
  c->th_ok = !pthread_create(&c->th, NULL, events, c); if (!c->th_ok || uvc_wrap(fd, c->uvc, &c->dev)) { c->dev = NULL; db_close(c); return NULL; }
  *err = 2; c->mode = pick_mode(uvc_get_format_descs(c->dev)); if (!c->mode.w) { db_close(c); return NULL; }
  uvc_stream_ctrl_t ctl; *err = 3; if (uvc_get_stream_ctrl_format_size(c->dev, &ctl, c->mode.mjpeg ? UVC_FRAME_FORMAT_MJPEG : UVC_FRAME_FORMAT_YUYV, c->mode.w, c->mode.h, c->mode.fps) || uvc_start_streaming(c->dev, &ctl, on_frame, c, 0)) { db_close(c); return NULL; } *err = 0; return c;
}
/** Neuestes Bild holen; 0 = in der Zeit kam keins, <0 = Puffer zu klein (Betrag = noetige Groesse) */
static long db_next(dbcam *c, void (*put)(void *, const uint8_t *, size_t), void *to, size_t cap, int ms) {
  struct timespec t; clock_gettime(CLOCK_REALTIME, &t); t.tv_nsec += (long)(ms % 1000) * 1000000L; t.tv_sec += ms / 1000 + t.tv_nsec / 1000000000L; t.tv_nsec %= 1000000000L; long r = 0;
  pthread_mutex_lock(&c->mx); while (c->seq == c->taken) if (pthread_cond_timedwait(&c->cv, &c->mx, &t) == ETIMEDOUT) break;
  if (c->seq != c->taken) { if (c->len > cap) r = -(long)c->len; else { put(to, c->buf, c->len); r = (long)c->len; c->taken = c->seq; } } pthread_mutex_unlock(&c->mx); return r;
}
#ifndef DBUVC_TEST
JNIEXPORT jlong JNICALL Java_de_h4y_deskblick_Uvc_open(JNIEnv *e, jclass k, jint fd, jintArray info) { (void)k; int err = 0; dbcam *c = db_open(fd, &err); jint v[5] = { err, 0, 0, 0, 0 }; if (c) { v[1] = c->mode.w; v[2] = c->mode.h; v[3] = c->mode.fps; v[4] = c->mode.mjpeg; } (*e)->SetIntArrayRegion(e, info, 0, 5, v); return (jlong)(intptr_t)c; }
typedef struct { JNIEnv *e; jbyteArray a; } jdst;
static void to_java(void *p, const uint8_t *d, size_t n) { jdst *t = p; (*t->e)->SetByteArrayRegion(t->e, t->a, 0, (jsize)n, (const jbyte *)d); }
JNIEXPORT jint JNICALL Java_de_h4y_deskblick_Uvc_next(JNIEnv *e, jclass k, jlong h, jbyteArray out, jint ms) { (void)k; jdst t = { e, out }; return (jint)db_next((dbcam *)(intptr_t)h, to_java, &t, (size_t)(*e)->GetArrayLength(e, out), ms); }
JNIEXPORT void JNICALL Java_de_h4y_deskblick_Uvc_close(JNIEnv *e, jclass k, jlong h) { (void)e; (void)k; db_close((dbcam *)(intptr_t)h); }
#endif
