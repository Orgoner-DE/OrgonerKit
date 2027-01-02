// Geraetetabelle und Zeilenformat. Reines C ohne ESP-IDF, damit es am PC testbar ist (test/table_test.c).
#pragma once
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#define TABLE_MAX 110
#define LINE_MAX_LEN 420
typedef struct {
    uint32_t cod, seq, full_seq, last_ms, sent_ms, full_ms;   // seq: letzte Aenderung, full_seq: letzte neue Nutzdaten
    uint8_t a[6], br, at, cn, al, sl, nl;
    int8_t rssi;
    bool used, sent_full;
    char nm[32];
    uint8_t adv[31], rsp[31];
} dev_t_;
typedef struct { dev_t_ d[TABLE_MAX]; uint32_t seq; int cur; } table_t;
void table_clear(table_t *t);
void table_resend(table_t *t);   // neue Gegenstelle: alles noch einmal voll senden
int table_count(const table_t *t, uint32_t now, uint32_t within_ms);
void table_le(table_t *t, const uint8_t a[6], uint8_t at, bool cn, bool is_rsp, const uint8_t *p, int len, int rssi, uint32_t now);
void table_br(table_t *t, const uint8_t a[6], uint32_t cod, const uint8_t *nm, int nl, int rssi, uint32_t now);
int table_line(const dev_t_ *d, bool full, char *out, size_t cap);              // ohne Zeilenende, 0 = passt nicht
int table_next_serial(table_t *t, uint32_t now, char *out, size_t cap);         // naechste faellige Zeile, 0 = nichts zu senden
