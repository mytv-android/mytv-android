/**
 *  Copyright (C) 2012  Juho Vähä-Herttua
 *
 *  This library is free software; you can redistribute it and/or
 *  modify it under the terms of the GNU Lesser General Public
 *  License as published by the Free Software Foundation; either
 *  version 2.1 of the License, or (at your option) any later version.
 *
 *  This library is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 *  Lesser General Public License for more details.
 *
 *=================================================================
 * Android stub of lib/dnssd.c (UxPlay, LGPL-2.1), modified for mytv:
 * - drop all dns_sd / avahi / Bonjour dependencies;
 * - keep name / hw_addr storage, features bitmaps, set_pk, and the
 *   exact TXT record contents produced upstream (utils_hwaddr_* kept);
 * - dnssd_register_raop / dnssd_register_airplay only BUILD the TXT
 *   records and return 0. Actual mDNS registration is done by the
 *   Kotlin side (NsdManager), which reads the TXT bytes through
 *   dnssd_get_raop_txt / dnssd_get_airplay_txt via JNI.
 */

#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <assert.h>

#include "dnssd.h"
#include "dnssdint.h"
#include "utils.h"

/* Growable DNS-SD TXT record buffer: sequence of entries
 * [len][key=value], same on-wire layout as dns_sd's TXTRecordRef. */
typedef struct txtbuf_s {
    char *data;
    int len;
    int cap;
} txtbuf_t;

struct dnssd_s {
    txtbuf_t raop_record;
    txtbuf_t airplay_record;

    char *name;
    int name_len;

    char *hw_addr;
    int hw_addr_len;

    char *pk;

    uint32_t features1;
    uint32_t features2;

    unsigned char pin_pw;
};

static int txtbuf_init(txtbuf_t *buf)
{
    buf->cap = 256;
    buf->len = 0;
    buf->data = (char *) malloc(buf->cap);
    return buf->data ? 0 : -1;
}

static void txtbuf_deinit(txtbuf_t *buf)
{
    free(buf->data);
    buf->data = NULL;
    buf->len = 0;
    buf->cap = 0;
}

/* reset for re-registration: upstream TXTRecordCreate overwrites the record */
static int txtbuf_reset(txtbuf_t *buf)
{
    if (!buf->data && txtbuf_init(buf) < 0) {
        return -1;
    }
    buf->len = 0;
    return 0;
}

static int txtbuf_add(txtbuf_t *buf, const char *key, int value_len, const char *value)
{
    /* entry = 1 length byte + "key=value", value may be empty */
    int entry_len = (int) strlen(key) + 1 /* '=' */ + value_len;
    if (entry_len > 255) {
        return -1;
    }
    if (buf->len + 1 + entry_len > buf->cap) {
        int newcap = buf->cap * 2;
        while (buf->len + 1 + entry_len > newcap) {
            newcap *= 2;
        }
        char *tmp = (char *) realloc(buf->data, newcap);
        if (!tmp) {
            return -1;
        }
        buf->data = tmp;
        buf->cap = newcap;
    }
    buf->data[buf->len++] = (char) entry_len;
    memcpy(buf->data + buf->len, key, strlen(key));
    buf->len += (int) strlen(key);
    buf->data[buf->len++] = '=';
    if (value_len > 0) {
        memcpy(buf->data + buf->len, value, value_len);
        buf->len += value_len;
    }
    return 0;
}

dnssd_t *
dnssd_init(const char *name, int name_len, const char *hw_addr, int hw_addr_len, int *error, unsigned char pin_pw)
{
    /* pin_pw = 0: no pin or password
                1: use onscreen pin for client access control
                2 or 3: require password for client access control */

    if (error) *error = DNSSD_ERROR_NOERROR;

    dnssd_t *dnssd = (dnssd_t *) calloc(1, sizeof(dnssd_t));
    if (!dnssd) {
        if (error) *error = DNSSD_ERROR_OUTOFMEM;
        return NULL;
    }

    dnssd->pin_pw = pin_pw;

    char *end = NULL;
    unsigned long features = strtoul(FEATURES_1, &end, 16);
    if (!end || (features & 0xFFFFFFFF) != features) {
        free(dnssd);
        if (error) *error = DNSSD_ERROR_BADFEATURES;
        return NULL;
    }
    dnssd->features1 = (uint32_t) features;

    features = strtoul(FEATURES_2, &end, 16);
    if (!end || (features & 0xFFFFFFFF) != features) {
        free(dnssd);
        if (error) *error = DNSSD_ERROR_BADFEATURES;
        return NULL;
    }
    dnssd->features2 = (uint32_t) features;

    dnssd->name_len = name_len;
    dnssd->name = (char *) calloc(1, name_len + 1);
    if (!dnssd->name) {
        free(dnssd);
        if (error) *error = DNSSD_ERROR_OUTOFMEM;
        return NULL;
    }
    memcpy(dnssd->name, name, name_len);

    dnssd->hw_addr_len = hw_addr_len;
    dnssd->hw_addr = (char *) calloc(1, dnssd->hw_addr_len);
    if (!dnssd->hw_addr) {
        free(dnssd->name);
        free(dnssd);
        if (error) *error = DNSSD_ERROR_OUTOFMEM;
        return NULL;
    }

    memcpy(dnssd->hw_addr, hw_addr, hw_addr_len);

    return dnssd;
}

void
dnssd_destroy(dnssd_t *dnssd)
{
    if (dnssd) {
        txtbuf_deinit(&dnssd->raop_record);
        txtbuf_deinit(&dnssd->airplay_record);
        free(dnssd);
    }
}

int
dnssd_register_raop(dnssd_t *dnssd, unsigned short port)
{
    char features[22] = {0};

    assert(dnssd);
    (void) port; /* no dns_sd registration on Android; caller (Kotlin NsdManager) owns advertising */

    snprintf(features, sizeof(features), "0x%X,0x%X", dnssd->features1, dnssd->features2);

    if (txtbuf_reset(&dnssd->raop_record) < 0) {
        return DNSSD_ERROR_OUTOFMEM;
    }

    /* TXT content mirrors upstream dnssd.c exactly (same keys, order, values) */
    if (txtbuf_add(&dnssd->raop_record, "ch", strlen(RAOP_CH), RAOP_CH) ||
        txtbuf_add(&dnssd->raop_record, "cn", strlen(RAOP_CN), RAOP_CN) ||
        txtbuf_add(&dnssd->raop_record, "da", strlen(RAOP_DA), RAOP_DA) ||
        txtbuf_add(&dnssd->raop_record, "et", strlen(RAOP_ET), RAOP_ET) ||
        txtbuf_add(&dnssd->raop_record, "vv", strlen(RAOP_VV), RAOP_VV) ||
        txtbuf_add(&dnssd->raop_record, "ft", (int) strlen(features), features) ||
        txtbuf_add(&dnssd->raop_record, "am", strlen(GLOBAL_MODEL), GLOBAL_MODEL) ||
        txtbuf_add(&dnssd->raop_record, "md", strlen(RAOP_MD), RAOP_MD) ||
        txtbuf_add(&dnssd->raop_record, "rhd", strlen(RAOP_RHD), RAOP_RHD)) {
        return DNSSD_ERROR_OUTOFMEM;
    }
    switch (dnssd->pin_pw) {
    case 2:
    case 3:
        if (txtbuf_add(&dnssd->raop_record, "pw", strlen("true"), "true") ||
            txtbuf_add(&dnssd->raop_record, "sf", 4, "0x84")) {
            return DNSSD_ERROR_OUTOFMEM;
        }
        break;
    case 1:
        if (txtbuf_add(&dnssd->raop_record, "pw", strlen("true"), "true") ||
            txtbuf_add(&dnssd->raop_record, "sf", 3, "0x8c")) {
            return DNSSD_ERROR_OUTOFMEM;
        }
        break;
    default:
        if (txtbuf_add(&dnssd->raop_record, "pw", strlen("false"), "false") ||
            txtbuf_add(&dnssd->raop_record, "sf", strlen(RAOP_SF), RAOP_SF)) {
            return DNSSD_ERROR_OUTOFMEM;
        }
        break;
    }
    if (txtbuf_add(&dnssd->raop_record, "sr", strlen(RAOP_SR), RAOP_SR) ||
        txtbuf_add(&dnssd->raop_record, "ss", strlen(RAOP_SS), RAOP_SS) ||
        txtbuf_add(&dnssd->raop_record, "sv", strlen(RAOP_SV), RAOP_SV) ||
        txtbuf_add(&dnssd->raop_record, "tp", strlen(RAOP_TP), RAOP_TP) ||
        txtbuf_add(&dnssd->raop_record, "txtvers", strlen(RAOP_TXTVERS), RAOP_TXTVERS) ||
        txtbuf_add(&dnssd->raop_record, "sf", strlen(RAOP_SF), RAOP_SF) ||
        txtbuf_add(&dnssd->raop_record, "vs", strlen(RAOP_VS), RAOP_VS) ||
        txtbuf_add(&dnssd->raop_record, "vn", strlen(RAOP_VN), RAOP_VN) ||
        txtbuf_add(&dnssd->raop_record, "pk", dnssd->pk ? (int) strlen(dnssd->pk) : 0, dnssd->pk)) {
        return DNSSD_ERROR_OUTOFMEM;
    }

    return 0; /* DNSSD_ERROR_NOERROR */
}

int
dnssd_register_airplay(dnssd_t *dnssd, unsigned short port)
{
    char device_id[3 * MAX_HWADDR_LEN];
    char features[22] = {0};

    assert(dnssd);
    (void) port; /* no dns_sd registration on Android; caller (Kotlin NsdManager) owns advertising */

    snprintf(features, sizeof(features), "0x%X,0x%X", dnssd->features1, dnssd->features2);

    /* Convert hardware address to string */
    if (utils_hwaddr_airplay(device_id, sizeof(device_id), dnssd->hw_addr, dnssd->hw_addr_len) < 0) {
        /* FIXME: handle better */
        return -1;
    }

    if (txtbuf_reset(&dnssd->airplay_record) < 0) {
        return DNSSD_ERROR_OUTOFMEM;
    }

    /* TXT content mirrors upstream dnssd.c exactly (same keys, order, values) */
    if (txtbuf_add(&dnssd->airplay_record, "deviceid", strlen(device_id), device_id) ||
        txtbuf_add(&dnssd->airplay_record, "features", (int) strlen(features), features)) {
        return DNSSD_ERROR_OUTOFMEM;
    }
    switch (dnssd->pin_pw) {
    case 1:   /* display onscreen pin */
    case 2:   /* require password */
    case 3:
        if (txtbuf_add(&dnssd->airplay_record, "pw", strlen("true"), "true") ||
            txtbuf_add(&dnssd->airplay_record, "flags", 3, "0x4")) {
            return DNSSD_ERROR_OUTOFMEM;
        }
        break;
    default:
        if (txtbuf_add(&dnssd->airplay_record, "pw", strlen("false"), "false") ||
            txtbuf_add(&dnssd->airplay_record, "flags", 3, "0x4")) {
            return DNSSD_ERROR_OUTOFMEM;
        }
        break;
    }
    if (txtbuf_add(&dnssd->airplay_record, "model", strlen(GLOBAL_MODEL), GLOBAL_MODEL) ||
        txtbuf_add(&dnssd->airplay_record, "pk", dnssd->pk ? (int) strlen(dnssd->pk) : 0, dnssd->pk) ||
        txtbuf_add(&dnssd->airplay_record, "pi", strlen(AIRPLAY_PI), AIRPLAY_PI) ||
        txtbuf_add(&dnssd->airplay_record, "srcvers", strlen(AIRPLAY_SRCVERS), AIRPLAY_SRCVERS) ||
        txtbuf_add(&dnssd->airplay_record, "vv", strlen(AIRPLAY_VV), AIRPLAY_VV)) {
        return DNSSD_ERROR_OUTOFMEM;
    }

    return 0; /* DNSSD_ERROR_NOERROR */
}

const char *
dnssd_get_raop_txt(dnssd_t *dnssd, int *length)
{
    *length = dnssd->raop_record.len;
    return dnssd->raop_record.data;
}

const char *
dnssd_get_airplay_txt(dnssd_t *dnssd, int *length)
{
    *length = dnssd->airplay_record.len;
    return dnssd->airplay_record.data;
}

const char *
dnssd_get_name(dnssd_t *dnssd, int *length)
{
    *length = dnssd->name_len;
    return dnssd->name;
}

const char *
dnssd_get_hw_addr(dnssd_t *dnssd, int *length)
{
    *length = dnssd->hw_addr_len;
    return dnssd->hw_addr;
}

void
dnssd_unregister_raop(dnssd_t *dnssd)
{
    assert(dnssd);
    txtbuf_reset(&dnssd->raop_record);
}

void
dnssd_unregister_airplay(dnssd_t *dnssd)
{
    assert(dnssd);
    txtbuf_reset(&dnssd->airplay_record);
}

uint64_t dnssd_get_airplay_features(dnssd_t *dnssd) {
    uint64_t features = ((uint64_t) dnssd->features2) << 32;
    features += (uint64_t) dnssd->features1;
    return features;
}

void dnssd_set_pk(dnssd_t *dnssd, char * pk_str) {
    dnssd->pk = pk_str;
}

void dnssd_set_airplay_features(dnssd_t *dnssd, int bit, int val) {
    uint32_t mask = 0;
    uint32_t *features = 0;
    if (bit < 0 || bit > 63) return;
    if (val < 0 || val > 1) return;
    if (bit >= 32) {
        mask = 0x1 << (bit - 32);
        features = &(dnssd->features2);
    } else {
        mask = 0x1 << bit;
        features = &(dnssd->features1);
    }
    if (val) {
        *features = *features | mask;
    } else {
        *features = *features & ~mask;
    }
}
