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
