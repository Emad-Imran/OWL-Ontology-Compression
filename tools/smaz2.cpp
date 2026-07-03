/* smaz2.c — tiny dictionary-based compressor/decompressor
   Build: a plain C compiler on Windows (e.g., Dev-C++) is fine.

   Usage:
     smaz2 c input.txt output.sz2   // compress
     smaz2 d input.sz2 output.txt   // decompress
*/

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <ctype.h>

#define TOK_MARK 0xFF   /* marker for dictionary token */
#define LIT_MARK 0x00   /* marker for single literal byte */

typedef struct {
    const char *s;
    int len;
} Token;

/* A small dictionary of frequent English/web substrings.
   NOTE: order matters; we’ll prefer earlier (and longer) entries. */
static const char *DICT_STRS[] = {
    " the ", " of ", " and ", " to ", " in ", " a ", " is ", " for ", " on ",
    " with ", " that ", " as ", " are ", " at ", " be ", " by ", " from ",
    " or ", " an ", " this ", " it ", " if ", " not ", " can ", " we ",
    " you ", " your ", " our ", " us ", " will ", " have ", " has ", " had ",
    " were ", " was ", " been ", " their ", " they ", " them ", " which ",
    " about ", " into ", " more ", " one ", " all ", " also ", " other ",
    " over ", " new ", " most ", " may ",
    /* common prefixes/suffixes/web bits */
    "http://", "https://", "www.", ".com", ".org", ".net", ".edu",
    ".html", ".php", ".jsp", ".json", ".xml",
    /* punctuation combos */
    ", ", ". ", "; ", ": ", " - ", " (", ") ", "[", "]", "{", "}", "\"",
    "'",
    /* single words, no surrounding space */
    "the", "and", "for", "with", "that", "this", "from", "into", "about",
    "have", "has", "was", "were", "been", "not", "can", "would", "should",
    "could", "there", "where", "which", "while", "when", "then", "than",
    "between", "because", "using", "use", "used", "data", "user", "file",
    "name", "value", "type", "class", "object", "method", "function"
};
static const int DICT_SIZE = (int)(sizeof(DICT_STRS) / sizeof(DICT_STRS[0]));
static Token DICT[260]; /* up to 255 tokens allowed by 1-byte index */

static void init_dict(void) {
    for (int i = 0; i < DICT_SIZE; ++i) {
        DICT[i].s   = DICT_STRS[i];
        DICT[i].len = (int)strlen(DICT_STRS[i]);
    }
}

/* Return the index of the LONGEST dictionary token that matches buf[pos..] */
static int longest_match(const unsigned char *buf, size_t len, size_t pos, int *out_tok_len) {
    int best = -1;
    int best_len = 0;
    for (int i = 0; i < DICT_SIZE; ++i) {
        int L = DICT[i].len;
        if ((int)(len - pos) >= L && L > best_len) {
            if (memcmp(buf + pos, DICT[i].s, (size_t)L) == 0) {
                best = i;
                best_len = L;
            }
        }
    }
    if (best >= 0) *out_tok_len = best_len;
    return best;
}

/* Read whole file to memory */
static int read_all(const char *path, unsigned char **out, size_t *outlen) {
    FILE *f = fopen(path, "rb");
    if (!f) return 0;
    if (fseek(f, 0, SEEK_END) != 0) { fclose(f); return 0; }
    long sz = ftell(f);
    if (sz < 0) { fclose(f); return 0; }
    rewind(f);
    unsigned char *buf = (unsigned char*)malloc((size_t)sz);
    if (!buf) { fclose(f); return 0; }
    size_t n = fread(buf, 1, (size_t)sz, f);
    fclose(f);
    if (n != (size_t)sz) { free(buf); return 0; }
    *out = buf; *outlen = n;
    return 1;
}

/* Write memory to file */
static int write_all(const char *path, const unsigned char *buf, size_t n) {
    FILE *f = fopen(path, "wb");
    if (!f) return 0;
    size_t w = fwrite(buf, 1, n, f);
    fclose(f);
    return w == n;
}

/* Compress: emit 0xFF <idx> for tokens; otherwise 0x00 <literal> */
static int compress_file(const char *inpath, const char *outpath) {
    unsigned char *in = NULL;
    size_t n = 0;
    if (!read_all(inpath, &in, &n)) {
        fprintf(stderr, "Cannot read '%s'\n", inpath);
        return 0;
    }

    /* Allocate output worst-case: 2 bytes per input byte (LIT_MARK + byte) */
    size_t cap = n * 2 + 16;
    unsigned char *out = (unsigned char*)malloc(cap);
    if (!out) { free(in); return 0; }
    size_t pos = 0, op = 0;

    while (pos < n) {
        int tok_len = 0;
        int idx = longest_match(in, n, pos, &tok_len);
        if (idx >= 0 && tok_len > 0) {
            if (op + 2 > cap) { /* grow */
                cap = cap * 2 + 16;
                out = (unsigned char*)realloc(out, cap);
                if (!out) { free(in); return 0; }
            }
            out[op++] = TOK_MARK;
            out[op++] = (unsigned char)idx; /* 0..254 */
            pos += (size_t)tok_len;
        } else {
            if (op + 2 > cap) {
                cap = cap * 2 + 16;
                out = (unsigned char*)realloc(out, cap);
                if (!out) { free(in); return 0; }
            }
            out[op++] = LIT_MARK;
            out[op++] = in[pos++];
        }
    }

    int ok = write_all(outpath, out, op);
    free(in);
    free(out);
    if (!ok) fprintf(stderr, "Cannot write '%s'\n", outpath);
    return ok;
}

static int decompress_file(const char *inpath, const char *outpath) {
    unsigned char *in = NULL;
    size_t n = 0;
    if (!read_all(inpath, &in, &n)) {
        fprintf(stderr, "Cannot read '%s'\n", inpath);
        return 0;
    }

    /* Guess output capacity: a bit larger than input */
    size_t cap = n * 4 + 16;
    unsigned char *out = (unsigned char*)malloc(cap);
    if (!out) { free(in); return 0; }
    size_t pos = 0, op = 0;

    while (pos < n) {
        unsigned char tag = in[pos++];
        if (tag == TOK_MARK) {
            if (pos >= n) { free(in); free(out); fprintf(stderr, "Corrupt stream\n"); return 0; }
            unsigned char idx = in[pos++];
            if (idx >= DICT_SIZE) { free(in); free(out); fprintf(stderr, "Bad token index\n"); return 0; }
            int L = DICT[idx].len;
            if (op + (size_t)L > cap) {
                cap = (op + L) * 2 + 16;
                out = (unsigned char*)realloc(out, cap);
                if (!out) { free(in); return 0; }
            }
            memcpy(out + op, DICT[idx].s, (size_t)L);
            op += (size_t)L;
        } else if (tag == LIT_MARK) {
            if (pos >= n) { free(in); free(out); fprintf(stderr, "Corrupt stream\n"); return 0; }
            if (op + 1 > cap) {
                cap = cap * 2 + 16;
                out = (unsigned char*)realloc(out, cap);
                if (!out) { free(in); return 0; }
            }
            out[op++] = in[pos++];
        } else {
            free(in); free(out);
            fprintf(stderr, "Unknown tag 0x%02X\n", tag);
            return 0;
        }
    }

    int ok = write_all(outpath, out, op);
    free(in);
    free(out);
    if (!ok) fprintf(stderr, "Cannot write '%s'\n", outpath);
    return ok;
}

int main(int argc, char **argv) {
    if (argc != 4) {
        fprintf(stderr, "Usage:\n  %s c <input> <output>\n  %s d <input> <output>\n", argv[0], argv[0]);
        return 1;
    }
    init_dict();

    char mode = tolower((unsigned char)argv[1][0]);
    const char *inpath = argv[2];
    const char *outpath = argv[3];

    int ok = 0;
    if (mode == 'c') {
        ok = compress_file(inpath, outpath);
    } else if (mode == 'd') {
        ok = decompress_file(inpath, outpath);
    } else {
        fprintf(stderr, "Mode must be 'c' or 'd'\n");
        return 1;
    }
    return ok ? 0 : 2;
}

