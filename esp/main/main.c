// 2H4Y // BLAUZAHN – ESP32 als Bluetooth-Empfaenger. Hoert nur zu: sucht LE und (ESP32) klassische Geraete,
// gibt Zeilen ueber USB aus und liefert die Oberflaeche ueber ein eigenes WLAN. Protokoll siehe README.
#include <stdio.h>
#include <string.h>
#include "cJSON.h"
#include "driver/uart.h"
#include "esp_app_desc.h"
#include "esp_bt.h"
#include "esp_bt_main.h"
#include "esp_event.h"
#include "esp_gap_ble_api.h"
#include "esp_http_server.h"
#include "esp_mac.h"
#include "esp_netif.h"
#include "esp_random.h"
#include "esp_timer.h"
#include "esp_wifi.h"
#include "freertos/FreeRTOS.h"
#include "freertos/event_groups.h"
#include "freertos/semphr.h"
#include "freertos/task.h"
#include "nvs_flash.h"
#include "soc/soc_caps.h"
#include "table.h"
#if CONFIG_BT_CLASSIC_ENABLED
#include "esp_gap_bt_api.h"
#define HAS_BR 1
#else
#define HAS_BR 0
#endif
#if SOC_USB_SERIAL_JTAG_SUPPORTED
#include "driver/usb_serial_jtag.h"
#endif

extern const uint8_t ui_start[] asm("_binary_ui_html_gz_start"), ui_end[] asm("_binary_ui_html_gz_end");
static table_t T;
static SemaphoreHandle_t mx, outmx;
static EventGroupHandle_t ev;
enum { EV_CHANGE = 1, EV_BR_DONE = 2, EV_NAME = 4 };
static bool wifi_ok;
static volatile bool on = true, want_le = true, want_br = HAS_BR, wifi_on = true, le_go;
static char ssid[33], pass[64];
static uint32_t boot_id;
static uint32_t ms(void) { return (uint32_t)(esp_timer_get_time() / 1000) + 1; }

/* ---- Ausgabe auf UART und natives USB ---- */
static void out(const char *s, int n) {
    xSemaphoreTake(outmx, portMAX_DELAY);
    uart_write_bytes(UART_NUM_0, s, n);
#if SOC_USB_SERIAL_JTAG_SUPPORTED
    usb_serial_jtag_write_bytes(s, n, 0);   // niemand verbunden: verwerfen statt warten
#endif
    xSemaphoreGive(outmx);
}

/* ---- Bluetooth LE ---- */
static void le_begin(void) {
    esp_ble_scan_params_t p = { .scan_type = BLE_SCAN_TYPE_ACTIVE, .own_addr_type = BLE_ADDR_TYPE_PUBLIC, .scan_filter_policy = BLE_SCAN_FILTER_ALLOW_ALL,
        .scan_interval = 160, .scan_window = wifi_on ? 96 : 160, .scan_duplicate = BLE_SCAN_DUPLICATE_DISABLE };   // mit WLAN bleibt Funkzeit fuer das Netz frei
    le_go = true; esp_ble_gap_set_scan_params(&p);
}
static void le_end(void) { le_go = false; esp_ble_gap_stop_scanning(); }
static void le_cb(esp_gap_ble_cb_event_t e, esp_ble_gap_cb_param_t *p) {
    if (e == ESP_GAP_BLE_SCAN_PARAM_SET_COMPLETE_EVT) { if (le_go) esp_ble_gap_start_scanning(0); return; }
    if (e != ESP_GAP_BLE_SCAN_RESULT_EVT || p->scan_rst.search_evt != ESP_GAP_SEARCH_INQ_RES_EVT || !on) return;
    struct ble_scan_result_evt_param *r = &p->scan_rst;
    bool cn = r->ble_evt_type == ESP_BLE_EVT_CONN_ADV || r->ble_evt_type == ESP_BLE_EVT_CONN_DIR_ADV, rsp = r->ble_evt_type == ESP_BLE_EVT_SCAN_RSP; uint32_t t = ms();
    xSemaphoreTake(mx, portMAX_DELAY);
    if (!rsp) table_le(&T, r->bda, r->ble_addr_type & 1, cn, false, r->ble_adv, r->adv_data_len, r->rssi, t);
    if (r->scan_rsp_len) table_le(&T, r->bda, r->ble_addr_type & 1, cn, true, r->ble_adv + r->adv_data_len, r->scan_rsp_len, r->rssi, t);
    xSemaphoreGive(mx);
}

/* ---- Klassisches Bluetooth ---- */
#if HAS_BR
static uint8_t ask[6];
static uint8_t no_name[8][6]; static int n_no_name;
static void br_cb(esp_bt_gap_cb_event_t e, esp_bt_gap_cb_param_t *p) {
    if (e == ESP_BT_GAP_DISC_RES_EVT && on) {
        uint32_t cod = 0; int rssi = 127, nl = 0; const uint8_t *nm = NULL;
        for (int i = 0; i < p->disc_res.num_prop; i++) {
            esp_bt_gap_dev_prop_t *q = &p->disc_res.prop[i];
            if (q->type == ESP_BT_GAP_DEV_PROP_COD) cod = *(uint32_t *)q->val;
            else if (q->type == ESP_BT_GAP_DEV_PROP_RSSI) rssi = *(int8_t *)q->val;
            else if (q->type == ESP_BT_GAP_DEV_PROP_BDNAME && q->len > 0) { nm = q->val; nl = strnlen((char *)nm, q->len); }
            else if (q->type == ESP_BT_GAP_DEV_PROP_EIR && !nl) { uint8_t l = 0, *x = esp_bt_gap_resolve_eir_data(q->val, ESP_BT_EIR_TYPE_CMPL_LOCAL_NAME, &l); if (!x) x = esp_bt_gap_resolve_eir_data(q->val, ESP_BT_EIR_TYPE_SHORT_LOCAL_NAME, &l); if (x) { nm = x; nl = l; } }
        }
        xSemaphoreTake(mx, portMAX_DELAY); table_br(&T, p->disc_res.bda, cod, nm, nl, rssi, ms());
        if (!nl) { bool known = false; for (int i = 0; i < TABLE_MAX; i++) if (T.d[i].used && T.d[i].br && T.d[i].nl && !memcmp(T.d[i].a, p->disc_res.bda, 6)) known = true; for (int i = 0; i < n_no_name; i++) if (!memcmp(no_name[i], p->disc_res.bda, 6)) known = true; if (!known && n_no_name < 8) memcpy(no_name[n_no_name++], p->disc_res.bda, 6); }
        xSemaphoreGive(mx);
    } else if (e == ESP_BT_GAP_DISC_STATE_CHANGED_EVT && p->disc_st_chg.state == ESP_BT_GAP_DISCOVERY_STOPPED) xEventGroupSetBits(ev, EV_BR_DONE);
    else if (e == ESP_BT_GAP_READ_REMOTE_NAME_EVT) {
        if (p->read_rmt_name.stat == ESP_BT_STATUS_SUCCESS) { int l = strnlen((char *)p->read_rmt_name.rmt_name, 248); xSemaphoreTake(mx, portMAX_DELAY); table_br(&T, ask, 0, p->read_rmt_name.rmt_name, l, 127, ms()); xSemaphoreGive(mx); }
        xEventGroupSetBits(ev, EV_NAME);
    }
}
static void br_round(void) {
    n_no_name = 0; xEventGroupClearBits(ev, EV_BR_DONE | EV_NAME);
    if (esp_bt_gap_start_discovery(ESP_BT_INQ_MODE_GENERAL_INQUIRY, 4, 0) != ESP_OK) { vTaskDelay(pdMS_TO_TICKS(500)); return; }   // 4 x 1,28 s
    if (!(xEventGroupWaitBits(ev, EV_BR_DONE | EV_CHANGE, pdFALSE, pdFALSE, pdMS_TO_TICKS(8000)) & EV_BR_DONE)) { esp_bt_gap_cancel_discovery(); xEventGroupWaitBits(ev, EV_BR_DONE, pdTRUE, pdFALSE, pdMS_TO_TICKS(1000)); return; }
    for (int i = 0; i < n_no_name && i < 3 && on && !(xEventGroupGetBits(ev) & EV_CHANGE); i++) { memcpy(ask, no_name[i], 6); xEventGroupClearBits(ev, EV_NAME); if (esp_bt_gap_read_remote_name(ask) == ESP_OK) xEventGroupWaitBits(ev, EV_NAME, pdTRUE, pdFALSE, pdMS_TO_TICKS(6000)); }
}
#else
static void br_round(void) { vTaskDelay(pdMS_TO_TICKS(500)); }
#endif

/* LE und klassisch abwechselnd: stoerungsarm und auf jedem Chip gleich */
static void radio_task(void *x) {
    for (;;) {
        xEventGroupClearBits(ev, EV_CHANGE); bool l = want_le, b = want_br && HAS_BR;
        if (!on || (!l && !b)) { xEventGroupWaitBits(ev, EV_CHANGE, pdFALSE, pdFALSE, portMAX_DELAY); continue; }
        if (l) { le_begin(); xEventGroupWaitBits(ev, EV_CHANGE, pdFALSE, pdFALSE, pdMS_TO_TICKS(b ? 7000 : 60000)); le_end(); vTaskDelay(pdMS_TO_TICKS(60)); }
        if (b && on && !(xEventGroupGetBits(ev) & EV_CHANGE)) br_round();
    }
}

/* ---- WLAN ---- */
static void wifi_apply(void) {
    if (!wifi_ok) { wifi_on = false; return; }
    esp_wifi_stop(); if (!wifi_on) return;
    wifi_config_t c = { .ap = { .channel = 6, .max_connection = 3, .authmode = WIFI_AUTH_WPA2_PSK, .beacon_interval = 200 } };
    strlcpy((char *)c.ap.ssid, ssid, sizeof c.ap.ssid); c.ap.ssid_len = strlen(ssid); strlcpy((char *)c.ap.password, pass, sizeof c.ap.password);
    esp_wifi_set_mode(WIFI_MODE_AP); esp_wifi_set_config(WIFI_IF_AP, &c); esp_wifi_start();
}
static void save(void) { nvs_handle_t h; if (nvs_open("bz", NVS_READWRITE, &h) == ESP_OK) { nvs_set_str(h, "ssid", ssid); nvs_set_str(h, "pass", pass); nvs_set_u8(h, "wifi", wifi_on); nvs_commit(h); nvs_close(h); } }
static void load(void) {
    uint8_t m[6]; esp_read_mac(m, ESP_MAC_BT); snprintf(ssid, sizeof ssid, "BLAUZAHN-%02X%02X", m[4], m[5]); strcpy(pass, "blauzahn777"); nvs_handle_t h;
    if (nvs_open("bz", NVS_READONLY, &h) == ESP_OK) { size_t n = sizeof ssid; nvs_get_str(h, "ssid", ssid, &n); n = sizeof pass; nvs_get_str(h, "pass", pass, &n); uint8_t w = 1; nvs_get_u8(h, "wifi", &w); wifi_on = w; nvs_close(h); }
}
static bool plain(const char *s, int lo, int hi) { int n = strlen(s); if (n < lo || n > hi) return false; for (; *s; s++) if (*s < 32 || *s > 126 || *s == '"' || *s == '\\') return false; return true; }

/* ---- Befehle: {"cmd":"hello"|"scan"|"clear"|"wifi"|"ap"}. WLAN-Einstellungen nur ueber das USB-Kabel ---- */
static int hi(char *o, size_t cap) {
    xSemaphoreTake(mx, portMAX_DELAY); int n = table_count(&T, ms(), 60000); xSemaphoreGive(mx);
    return snprintf(o, cap, "{\"t\":\"hi\",\"fw\":\"%s\",\"chip\":\"%s\",\"br\":%d,\"wifi\":%d,\"ssid\":\"%s\",\"scan\":%d,\"n\":%d,\"heap\":%lu,\"min\":%lu}", esp_app_get_description()->version, CONFIG_IDF_TARGET, HAS_BR, wifi_on, ssid, on, n, (unsigned long)esp_get_free_heap_size(), (unsigned long)esp_get_minimum_free_heap_size());
}
static int num(cJSON *j, const char *k, int d) { cJSON *v = cJSON_GetObjectItem(j, k); return cJSON_IsNumber(v) ? v->valueint : cJSON_IsBool(v) ? cJSON_IsTrue(v) : d; }
static int command(const char *line, bool usb, char *o, size_t cap) {
    cJSON *j = cJSON_Parse(line); const char *c = cJSON_GetStringValue(cJSON_GetObjectItem(j, "cmd")); const char *err = NULL; bool wifi = false;
    if (!c) err = "Befehl nicht verstanden";
    else if (!strcmp(c, "hello")) { xSemaphoreTake(mx, portMAX_DELAY); table_resend(&T); xSemaphoreGive(mx); }
    else if (!strcmp(c, "scan")) { bool o1 = num(j, "on", 1), l = num(j, "le", 1), b = num(j, "br", 1); if (o1 != on || l != want_le || b != want_br) { on = o1; want_le = l; want_br = b; xEventGroupSetBits(ev, EV_CHANGE); } }
    else if (!strcmp(c, "clear")) { xSemaphoreTake(mx, portMAX_DELAY); table_clear(&T); xSemaphoreGive(mx); }
    else if (!usb) err = "Das geht nur am USB-Kabel";
    else if (!strcmp(c, "wifi")) { wifi_on = num(j, "on", 1); wifi = true; }
    else if (!strcmp(c, "ap")) { const char *s = cJSON_GetStringValue(cJSON_GetObjectItem(j, "ssid")), *p = cJSON_GetStringValue(cJSON_GetObjectItem(j, "pass")); if (!s || !p || !plain(s, 1, 31) || !plain(p, 8, 63)) err = "Netzname oder Passwort ungueltig"; else { strlcpy(ssid, s, sizeof ssid); strlcpy(pass, p, sizeof pass); wifi_on = true; wifi = true; } }
    else err = "Unbekannter Befehl";
    cJSON_Delete(j); if (wifi) { save(); wifi_apply(); xEventGroupSetBits(ev, EV_CHANGE); }
    return err ? snprintf(o, cap, "{\"t\":\"err\",\"m\":\"%s\"}", err) : hi(o, cap);
}

/* ---- HTTP: Oberflaeche und Abfrage ---- */
static esp_err_t h_ui(httpd_req_t *r) { httpd_resp_set_type(r, "text/html; charset=utf-8"); httpd_resp_set_hdr(r, "Content-Encoding", "gzip"); httpd_resp_set_hdr(r, "Cache-Control", "no-cache"); return httpd_resp_send(r, (const char *)ui_start, ui_end - ui_start); }
static esp_err_t h_poll(httpd_req_t *r) {
    char q[32] = "", v[16] = ""; uint32_t since = 0; if (httpd_req_get_url_query_str(r, q, sizeof q) == ESP_OK && httpd_query_key_value(q, "s", v, sizeof v) == ESP_OK) since = strtoul(v, NULL, 10);
    static char b[2048]; int n; // ein httpd-Task: der Puffer gehoert immer nur einer Anfrage
    httpd_resp_set_type(r, "application/json"); httpd_resp_set_hdr(r, "Cache-Control", "no-store"); xSemaphoreTake(mx, portMAX_DELAY); uint32_t s = T.seq; xSemaphoreGive(mx); n = snprintf(b, sizeof b, "{\"boot\":%lu,\"seq\":%lu,\"l\":[", (unsigned long)boot_id, (unsigned long)s); bool first = true;
    if (!since) { n += hi(b + n, sizeof b - n); first = false; }
    for (int i = 0; i < TABLE_MAX; i++) {
        if (sizeof b - n < LINE_MAX_LEN) { if (httpd_resp_send_chunk(r, b, n) != ESP_OK) return ESP_FAIL; n = 0; }
        xSemaphoreTake(mx, portMAX_DELAY); dev_t_ *d = &T.d[i]; if (d->used && d->seq > since) { if (!first) b[n++] = ','; first = false; n += table_line(d, d->full_seq > since, b + n, sizeof b - n); } xSemaphoreGive(mx);
    }
    b[n++] = ']'; b[n++] = '}'; if (httpd_resp_send_chunk(r, b, n) != ESP_OK) return ESP_FAIL; return httpd_resp_send_chunk(r, NULL, 0);
}
static esp_err_t h_cmd(httpd_req_t *r) { char b[256], o[320]; int n = 0, k; if (r->content_len >= sizeof b) return httpd_resp_send_err(r, HTTPD_400_BAD_REQUEST, "zu lang"); while (n < (int)r->content_len && (k = httpd_req_recv(r, b + n, r->content_len - n)) > 0) n += k; b[n] = 0; n = command(b, false, o, sizeof o); httpd_resp_set_type(r, "application/json"); return httpd_resp_send(r, o, n); }
static void http_begin(void) {
    httpd_config_t c = HTTPD_DEFAULT_CONFIG(); c.stack_size = 6144; c.max_open_sockets = 5; c.lru_purge_enable = true; httpd_handle_t h; if (httpd_start(&h, &c) != ESP_OK) return;
    const httpd_uri_t u[] = { { "/", HTTP_GET, h_ui, NULL }, { "/api/poll", HTTP_GET, h_poll, NULL }, { "/api/cmd", HTTP_POST, h_cmd, NULL } }; for (int i = 0; i < 3; i++) httpd_register_uri_handler(h, &u[i]);
}

/* ---- USB-Zeilen ---- */
static void tx_task(void *x) { static char b[LINE_MAX_LEN + 2]; for (;;) { int n = 0; if (on) { xSemaphoreTake(mx, portMAX_DELAY); n = table_next_serial(&T, ms(), b, LINE_MAX_LEN); xSemaphoreGive(mx); } if (n) { b[n++] = '\n'; out(b, n); } else vTaskDelay(pdMS_TO_TICKS(25)); } }
typedef struct { char b[300]; int n; } lbuf;
static void feed(lbuf *l, const uint8_t *d, int n) { static char o[330]; for (int i = 0; i < n; i++) { if (d[i] == '\n' || d[i] == '\r') { l->b[l->n] = 0; if (l->n && l->b[0] == '{') { int k = command(l->b, true, o, sizeof o - 2); o[k++] = '\n'; out(o, k); } l->n = 0; } else if (l->n < (int)sizeof l->b - 1) l->b[l->n++] = d[i]; } }
static void rx_task(void *x) {
    static lbuf a; uint8_t d[64];
#if SOC_USB_SERIAL_JTAG_SUPPORTED
    static lbuf u;
#endif
    for (;;) {
        int n = uart_read_bytes(UART_NUM_0, d, sizeof d, pdMS_TO_TICKS(30)); if (n > 0) feed(&a, d, n);
#if SOC_USB_SERIAL_JTAG_SUPPORTED
        n = usb_serial_jtag_read_bytes(d, sizeof d, pdMS_TO_TICKS(10)); if (n > 0) feed(&u, d, n);
#endif
    }
}

void app_main(void) {
    esp_err_t e = nvs_flash_init(); if (e == ESP_ERR_NVS_NO_FREE_PAGES || e == ESP_ERR_NVS_NEW_VERSION_FOUND) { ESP_ERROR_CHECK(nvs_flash_erase()); ESP_ERROR_CHECK(nvs_flash_init()); }
    mx = xSemaphoreCreateMutex(); outmx = xSemaphoreCreateMutex(); ev = xEventGroupCreate(); boot_id = esp_random() & 0x7fffffff; load();
    uart_config_t uc = { .baud_rate = 115200, .data_bits = UART_DATA_8_BITS, .parity = UART_PARITY_DISABLE, .stop_bits = UART_STOP_BITS_1, .source_clk = UART_SCLK_DEFAULT }; uart_param_config(UART_NUM_0, &uc); ESP_ERROR_CHECK(uart_driver_install(UART_NUM_0, 1024, 2048, 0, NULL, 0));
#if SOC_USB_SERIAL_JTAG_SUPPORTED
    usb_serial_jtag_driver_config_t jc = { .rx_buffer_size = 1024, .tx_buffer_size = 4096 }; ESP_ERROR_CHECK(usb_serial_jtag_driver_install(&jc));
#endif
    esp_bt_controller_config_t bc = BT_CONTROLLER_INIT_CONFIG_DEFAULT();
#if !HAS_BR
    esp_bt_controller_mem_release(ESP_BT_MODE_CLASSIC_BT);
#endif
    ESP_ERROR_CHECK(esp_bt_controller_init(&bc)); ESP_ERROR_CHECK(esp_bt_controller_enable(HAS_BR ? ESP_BT_MODE_BTDM : ESP_BT_MODE_BLE)); ESP_ERROR_CHECK(esp_bluedroid_init()); ESP_ERROR_CHECK(esp_bluedroid_enable()); ESP_ERROR_CHECK(esp_ble_gap_register_callback(le_cb));
#if HAS_BR
    ESP_ERROR_CHECK(esp_bt_gap_register_callback(br_cb)); esp_bt_gap_set_scan_mode(ESP_BT_NON_CONNECTABLE, ESP_BT_NON_DISCOVERABLE);   // selbst unsichtbar
#endif
    // Bluetooth hat Vorrang: klappt das WLAN nicht, laeuft der Scanner ueber USB trotzdem
    ESP_ERROR_CHECK(esp_netif_init()); ESP_ERROR_CHECK(esp_event_loop_create_default()); esp_netif_create_default_wifi_ap(); wifi_init_config_t wc = WIFI_INIT_CONFIG_DEFAULT(); wifi_ok = esp_wifi_init(&wc) == ESP_OK;
    if (wifi_ok) { wifi_apply(); http_begin(); } else wifi_on = false;
    char h[330]; int n = hi(h, sizeof h - 2); h[n++] = '\n'; out(h, n);
    xTaskCreate(radio_task, "funk", 4096, NULL, 5, NULL); xTaskCreate(tx_task, "tx", 3072, NULL, 4, NULL); xTaskCreate(rx_task, "rx", 5120, NULL, 4, NULL);
}
