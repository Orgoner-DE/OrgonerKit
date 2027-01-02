#include "../esp/main/table.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>
int main(void) {
    static table_t t; char o[LINE_MAX_LEN]; uint8_t a[6] = {0xC0, 1, 2, 3, 4, 5}, p[] = {2, 1, 6}, r[] = {5, 9, 'A', 'B', '"', '\\'};
    table_le(&t, a, 1, true, false, p, 3, -60, 1000); table_le(&t, a, 1, false, true, r, 6, -61, 1010);
    int n = table_next_serial(&t, 1020, o, sizeof o); assert(n == (int)strlen(o)); puts(o); assert(!strcmp(o, "{\"t\":\"d\",\"k\":\"le\",\"a\":\"c00102030405\",\"r\":-61,\"at\":1,\"cn\":1,\"p\":\"02010605094142225c\"}"));
    assert(!table_next_serial(&t, 1030, o, sizeof o)); table_le(&t, a, 1, true, false, p, 3, -50, 1100); assert(!table_next_serial(&t, 1200, o, sizeof o));
    assert(table_next_serial(&t, 1600, o, sizeof o)); puts(o); assert(!strcmp(o, "{\"t\":\"r\",\"k\":\"le\",\"a\":\"c00102030405\",\"r\":-50}")); assert(!table_next_serial(&t, 9000, o, sizeof o));
    table_resend(&t); assert(table_next_serial(&t, 9600, o, sizeof o) && strstr(o, "\"t\":\"d\""));
    table_br(&t, a, 0x240414, (const uint8_t *)"BT SPEAKER", 10, -48, 9700); assert(table_next_serial(&t, 9700, o, sizeof o)); puts(o); assert(strstr(o, "\"k\":\"br\"") && strstr(o, "\"c\":2360340") && strstr(o, "4254205350"));
    uint8_t q[6] = {9, 9, 9, 9, 9, 9}; table_br(&t, q, 0x240414, (const uint8_t *)"X", 1, 127, 9800); assert(table_next_serial(&t, 9800, o, sizeof o) && strstr(o, "\"r\":127")); table_br(&t, q, 0, (const uint8_t *)"", 0, -40, 9900); table_br(&t, q, 0, (const uint8_t *)"XY", 2, 127, 9950); assert(table_next_serial(&t, 10400, o, sizeof o) && strstr(o, "\"r\":-40"));
    uint8_t big[62]; memset(big, 7, 62); for (int i = 0; i < 400; i++) { uint8_t b[6] = {1, 2, 3, 4, i >> 8, i}; table_le(&t, b, 0, 1, 0, big, 62, -90, 10000 + i); table_le(&t, b, 0, 1, 1, big, 62, -90, 10000 + i); table_br(&t, b, 0xffffffff, (uint8_t *)"0123456789012345678901234567890123456789", 40, -127, 10000 + i); }
    table_le(&t, a, 1, true, false, p, 3, 5, 10450); assert(table_count(&t, 10400, 5000) == TABLE_MAX); int k = 0, mx = 0; while ((n = table_next_serial(&t, 10500, o, sizeof o))) { k++; if (n > mx) mx = n; } printf("Zeilen %d, laengste %d, Tabelle %zu Byte\n", k, mx, sizeof t); assert(k == TABLE_MAX && mx < 260);
    puts("Tabelle ok"); return 0;
}
