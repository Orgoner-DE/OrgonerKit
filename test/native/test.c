// Prueft Formatwahl und Bildweitergabe ohne Geraet (libuvc nachgebildet).
#define DBUVC_TEST
#include <assert.h>
#include <stdio.h>
#include "../../android/native/dbuvc.c"
static uvc_format_desc_t *FM; static uvc_frame_callback_t *CB; static void *UP; static int asked[4];
uvc_error_t uvc_init(uvc_context_t **c, struct libusb_context *u) { (void)u; *c = (void *)8; return 0; } void uvc_exit(uvc_context_t *c) { (void)c; }
uvc_error_t uvc_wrap(int fd, uvc_context_t *c, uvc_device_handle_t **d) { (void)c; if (fd < 0) return UVC_ERROR_ACCESS; *d = (void *)8; return 0; } void uvc_close(uvc_device_handle_t *d) { (void)d; CB = NULL; }
const uvc_format_desc_t *uvc_get_format_descs(uvc_device_handle_t *d) { (void)d; return FM; }
uvc_error_t uvc_get_stream_ctrl_format_size(uvc_device_handle_t *d, uvc_stream_ctrl_t *c, enum uvc_frame_format f, int w, int h, int fps) { (void)d; (void)c; asked[0] = f == UVC_FRAME_FORMAT_MJPEG; asked[1] = w; asked[2] = h; asked[3] = fps; return 0; }
uvc_error_t uvc_start_streaming(uvc_device_handle_t *d, uvc_stream_ctrl_t *c, uvc_frame_callback_t *cb, void *u, uint8_t f) { (void)d; (void)c; (void)f; CB = cb; UP = u; return 0; }
static void put(void *to, const uint8_t *d, size_t n) { memcpy(to, d, n); }
static uint32_t F(int fps) { return 10000000u / (uint32_t)fps; }
static void frames(uvc_format_desc_t *fm, uvc_frame_desc_t *f, int n) { fm->frame_descs = NULL; for (int i = 0; i < n; i++) DL_APPEND(fm->frame_descs, &f[i]); }
int main(void) {
  // typischer HDMI-Stick (MS2109): MJPEG bis 1080p30 und 720p60, unkomprimiert 1080p nur mit 5 Bildern
  uint32_t a[] = { F(30), F(25), F(20), F(10), F(5), 0 }, b[] = { F(60), F(50), F(30), F(20), F(10), 0 }, y[] = { F(5), 0 }, z[] = { F(30), F(20), F(10), F(5), 0 };
  uvc_frame_desc_t mj[] = { { .wWidth = 1920, .wHeight = 1080, .intervals = a }, { .wWidth = 1280, .wHeight = 720, .intervals = b }, { .wWidth = 640, .wHeight = 480, .intervals = b } }, yu[] = { { .wWidth = 1920, .wHeight = 1080, .intervals = y }, { .wWidth = 640, .wHeight = 480, .intervals = z } };
  uvc_format_desc_t f1 = { .bDescriptorSubtype = UVC_VS_FORMAT_MJPEG }, f2 = { .bDescriptorSubtype = UVC_VS_FORMAT_UNCOMPRESSED, .fourccFormat = "YUY2" }, f3 = { .bDescriptorSubtype = UVC_VS_FORMAT_UNCOMPRESSED, .fourccFormat = "NV12" }; frames(&f1, mj, 3); frames(&f2, yu, 2); f1.next = &f2; f2.next = &f3;
  dbmode m = pick_mode(&f1); assert(m.w == 1920 && m.h == 1080 && m.mjpeg && m.fps == 30); m = pick_mode(&f2); assert(m.w == 640 && !m.mjpeg && m.fps == 30); assert(pick_mode(&f3).w == 0); assert(pick_mode(NULL).w == 0);
  uint32_t k[] = { F(60), F(30), 0 }; uvc_frame_desc_t vk[] = { { .wWidth = 3840, .wHeight = 2160, .intervals = k }, { .wWidth = 1920, .wHeight = 1080, .intervals = k } }; uvc_format_desc_t f4 = { .bDescriptorSubtype = UVC_VS_FORMAT_MJPEG }; frames(&f4, vk, 2); m = pick_mode(&f4); assert(m.w == 1920 && m.fps == 30);
  int err; FM = &f3; assert(!db_open(3, &err) && err == 2); assert(!db_open(-1, &err) && err == 1); FM = &f1; dbcam *c = db_open(3, &err); assert(c && !err && asked[0] && asked[1] == 1920 && asked[3] == 30);
  uint8_t *d = calloc(1, 200000), *o = calloc(1, 200000); d[0] = 0xFF; d[1] = 0xD8; uvc_frame_t f = { .data = d, .data_bytes = 1000 };
  assert(db_next(c, put, o, 200000, 50) == 0); d[2] = 1; CB(&f, UP); d[2] = 2; f.data_bytes = 150000; CB(&f, UP); assert(db_next(c, put, o, 1000, 50) == -150000); assert(db_next(c, put, o, 200000, 50) == 150000 && o[2] == 2); assert(db_next(c, put, o, 200000, 20) == 0); // nur das neueste, und nur einmal
  d[0] = 0; CB(&f, UP); d[0] = 0xFF; f.data_bytes = 10; CB(&f, UP); assert(db_next(c, put, o, 200000, 20) == 0); /* kaputte Bilder fallen raus */ db_close(c); free(d); free(o); puts("dbuvc: alles ok"); return 0;
}
