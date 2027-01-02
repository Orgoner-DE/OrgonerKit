#include "table.h"
#include <stdio.h>
#include <string.h>

// Alter in ms; Meldungen aus zwei Tasks koennen sich um ein paar ms ueberholen, das darf nie negativ und damit riesig werden
static uint32_t age(uint32_t now, uint32_t then) { int32_t d = (int32_t)(now - then); return d > 0 ? (uint32_t)d : 0; }
void table_clear(table_t *t) { memset(t->d, 0, sizeof t->d); t->cur = 0; }
void table_resend(table_t *t) { for (int i = 0; i < TABLE_MAX; i++) t->d[i].sent_full = false; }
int table_count(const table_t *t, uint32_t now, uint32_t within) { int n = 0; for (int i = 0; i < TABLE_MAX; i++) if (t->d[i].used && age(now, t->d[i].last_ms) < within) n++; return n; }

static dev_t_ *slot(table_t *t, const uint8_t a[6], uint8_t br, uint32_t now) {
    dev_t_ *free_ = NULL, *old = &t->d[0];
    for (int i = 0; i < TABLE_MAX; i++) {
        dev_t_ *d = &t->d[i];
        if (!d->used) { if (!free_) free_ = d; continue; }
        if (d->br == br && !memcmp(d->a, a, 6)) return d;
        if (age(now, d->last_ms) > age(now, old->last_ms)) old = d;
    }
    dev_t_ *d = free_ ? free_ : old;      // voll: das am laengsten stille Geraet weicht
    memset(d, 0, sizeof *d); memcpy(d->a, a, 6); d->br = br; d->used = true; d->rssi = 127;   // 127: Staerke noch unbekannt
    return d;
}
static void touch(table_t *t, dev_t_ *d, int rssi, uint32_t now, bool changed) {
    if (rssi >= -127 && rssi <= 20) d->rssi = (int8_t)rssi;
    d->last_ms = now; d->seq = ++t->seq;
    if (changed || !d->full_seq) { d->full_seq = d->seq; d->sent_full = false; }
}
void table_le(table_t *t, const uint8_t a[6], uint8_t at, bool cn, bool is_rsp, const uint8_t *p, int len, int rssi, uint32_t now) {
    dev_t_ *d = slot(t, a, 0, now); bool ch = false;
    uint8_t *dst = is_rsp ? d->rsp : d->adv, *dl = is_rsp ? &d->sl : &d->al;
    if (len < 0) len = 0;
    if (len > 31) len = 31;
    if (*dl != len || memcmp(dst, p, len)) { memcpy(dst, p, len); *dl = (uint8_t)len; ch = true; }
    if (d->at != at) { d->at = at; ch = true; }
    if (!is_rsp && d->cn != cn) { d->cn = cn; ch = true; }
    touch(t, d, rssi, now, ch);
}
void table_br(table_t *t, const uint8_t a[6], uint32_t cod, const uint8_t *nm, int nl, int rssi, uint32_t now) {
    dev_t_ *d = slot(t, a, 1, now); bool ch = false;
    if (nl > (int)sizeof d->nm) nl = sizeof d->nm;
    if (nl > 0 && (d->nl != nl || memcmp(d->nm, nm, nl))) { memcpy(d->nm, nm, nl); d->nl = (uint8_t)nl; ch = true; }
    if (cod && d->cod != cod) { d->cod = cod; ch = true; }
    touch(t, d, rssi, now, ch);
}
static int hex(char *o, const uint8_t *p, int n) { static const char H[] = "0123456789abcdef"; for (int i = 0; i < n; i++) { o[i * 2] = H[p[i] >> 4]; o[i * 2 + 1] = H[p[i] & 15]; } return n * 2; }
int table_line(const dev_t_ *d, bool full, char *o, size_t cap) {
    if (cap < 260) return 0;
    int n = sprintf(o, "{\"t\":\"%c\",\"k\":\"%s\",\"a\":\"", full ? 'd' : 'r', d->br ? "br" : "le");
    n += hex(o + n, d->a, 6); n += sprintf(o + n, "\",\"r\":%d", d->rssi);
    if (full && d->br) { n += sprintf(o + n, ",\"c\":%lu", (unsigned long)d->cod); if (d->nl) { n += sprintf(o + n, ",\"nx\":\""); n += hex(o + n, (const uint8_t *)d->nm, d->nl); o[n++] = '"'; } }
    else if (full) { n += sprintf(o + n, ",\"at\":%u,\"cn\":%u,\"p\":\"", d->at, d->cn); n += hex(o + n, d->adv, d->al); n += hex(o + n, d->rsp, d->sl); o[n++] = '"'; }
    o[n++] = '}'; o[n] = 0; return n;
}
int table_next_serial(table_t *t, uint32_t now, char *o, size_t cap) {
    for (int k = 0; k < TABLE_MAX; k++) {
        dev_t_ *d = &t->d[(t->cur + k) % TABLE_MAX];
        if (!d->used || !d->seq) continue;
        bool full = !d->sent_full || age(now, d->full_ms) > 20000;
        if (d->sent_ms && (int32_t)(d->last_ms - d->sent_ms) <= 0 && d->sent_full) continue;  // seit dem letzten Senden nichts Neues
        if (d->sent_ms && age(now, d->sent_ms) < 500) continue;                                     // hoechstens 2 Zeilen/s je Geraet
        int n = table_line(d, full, o, cap); if (!n) return 0;
        d->sent_ms = now ? now : 1; if (full) { d->sent_full = true; d->full_ms = now; }
        t->cur = (t->cur + k + 1) % TABLE_MAX; return n;
    }
    return 0;
}
