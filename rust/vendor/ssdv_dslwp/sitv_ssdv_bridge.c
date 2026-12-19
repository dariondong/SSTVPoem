/* SPDX-License-Identifier: GPL-3.0-or-later */
/*
 * Thin C helpers around the vendored DSLWP SSDV decoder, called from Rust.
 * Keeps the large `ssdv_t` layout and mode enum on the C side; Rust only sees
 * plain packet bytes and header fields.
 */
#include "ssdv.h"

#include <stdint.h>
#include <stddef.h>
#include <string.h>

int sitv_ssdv_is_packet(const uint8_t *packet, int *errors)
{
    uint8_t copy[SSDV_PKT_SIZE_DSLWP];
    memcpy(copy, packet, sizeof(copy));
    return ssdv_dec_is_packet(copy, errors, ssdv_dslwp_mode) == SSDV_OK ? 1 : 0;
}

void sitv_ssdv_header(const uint8_t *packet, int *image_id, int *packet_id,
                      int *width, int *height, int *quality, int *eoi,
                      uint32_t *mcu_count)
{
    ssdv_packet_info_t info;
    memset(&info, 0, sizeof(info));
    ssdv_dec_header(&info, packet, ssdv_dslwp_mode);
    *image_id = info.image_id;
    *packet_id = info.packet_id;
    *width = info.width;
    *height = info.height;
    *quality = info.quality;
    *eoi = info.eoi;
    *mcu_count = info.mcu_count;
}

/*
 * Decode a sorted array of `count` 218-byte DSLWP packets into a baseline
 * JPEG. Packets are contiguous (`packets + i * 218`). Returns 0 on success.
 */
int sitv_ssdv_decode_packets(const uint8_t *packets, int count, uint8_t *out,
                             size_t out_cap, size_t *out_len)
{
    ssdv_t dec;
    uint8_t *jpeg = NULL;
    size_t jpeg_len = 0;
    int i;

    memset(&dec, 0, sizeof(dec));
    if (ssdv_dec_init(&dec) != SSDV_OK)
        return -1;
    if (ssdv_dec_set_buffer(&dec, out, out_cap) != SSDV_OK)
        return -2;
    for (i = 0; i < count; i++) {
        char r = ssdv_dec_feed(&dec, packets + (size_t)i * SSDV_PKT_SIZE_DSLWP,
                               ssdv_dslwp_mode);
        if (r != SSDV_FEED_ME && r != SSDV_OK)
            return -3;
    }
    if (ssdv_dec_get_jpeg(&dec, &jpeg, &jpeg_len) != SSDV_OK ||
        jpeg == NULL || jpeg_len == 0)
        return -4;
    if (jpeg_len > out_cap)
        return -5;
    memcpy(out, jpeg, jpeg_len);
    *out_len = jpeg_len;
    return 0;
}

/*
 * Encode a JPEG into standard 256-byte SSDV packets (normal mode, with the
 * 32-byte Reed-Solomon parity). `packets` may be NULL to query the size; in
 * that case only *out_len is required.
 */
int sitv_ssdv_encode_jpeg(const uint8_t *jpeg, size_t jpeg_len,
                          const char *callsign, int image_id, int quality,
                          uint8_t *packets, size_t out_cap, size_t *packets_len,
                          int *packet_count)
{
    ssdv_t enc;
    uint8_t packet[SSDV_PKT_SIZE];
    char call[SSDV_MAX_CALLSIGN + 1];
    size_t total = 0;
    int count = 0;
    int i;

    if (jpeg == NULL || jpeg_len == 0 || callsign == NULL || packets_len == NULL)
        return -1;
    for (i = 0; i < SSDV_MAX_CALLSIGN && callsign[i] != '\0'; i++)
        call[i] = callsign[i];
    call[i] = '\0';
    memset(&enc, 0, sizeof(enc));
    if (ssdv_enc_init(&enc, SSDV_TYPE_NORMAL, call, (uint8_t)image_id,
                      (int8_t)quality) != SSDV_OK)
        return -2;
    if (ssdv_enc_set_buffer(&enc, packet) != SSDV_OK)
        return -3;
    ssdv_enc_feed(&enc, (uint8_t *)jpeg, jpeg_len);
    for (;;) {
        char r = ssdv_enc_get_packet(&enc);
        if (r == SSDV_OK) {
            if (packets != NULL) {
                if (total + enc.pkt_size > out_cap)
                    return -4;
                memcpy(packets + total, packet, enc.pkt_size);
            }
            total += enc.pkt_size;
            count++;
            continue;
        }
        if (r == SSDV_EOI)
            break;
        return -5;
    }
    *packets_len = total;
    if (packet_count != NULL)
        *packet_count = count;
    return 0;
}

/*
 * Decode standard 256-byte SSDV packets into the embedded baseline JPEG.
 * Useful for round-trip tests and for importing .ssdv packet files.
 */
int sitv_ssdv_decode_normal(const uint8_t *packets, int count, uint8_t *out,
                            size_t out_cap, size_t *out_len)
{
    ssdv_t dec;
    uint8_t *jpeg = NULL;
    size_t jpeg_len = 0;
    int i;

    memset(&dec, 0, sizeof(dec));
    if (packets == NULL || count <= 0 || out == NULL || out_len == NULL)
        return -1;
    if (ssdv_dec_init(&dec) != SSDV_OK)
        return -2;
    if (ssdv_dec_set_buffer(&dec, out, out_cap) != SSDV_OK)
        return -3;
    for (i = 0; i < count; i++) {
        char r = ssdv_dec_feed(&dec, packets + (size_t)i * SSDV_PKT_SIZE,
                               ssdv_normal_mode);
        if (r != SSDV_FEED_ME && r != SSDV_OK)
            return -4;
    }
    if (ssdv_dec_get_jpeg(&dec, &jpeg, &jpeg_len) != SSDV_OK ||
        jpeg == NULL || jpeg_len == 0)
        return -5;
    if (jpeg_len > out_cap)
        return -6;
    memcpy(out, jpeg, jpeg_len);
    *out_len = jpeg_len;
    return 0;
}
