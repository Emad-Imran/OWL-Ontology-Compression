/*
 * main.c - Command-line wrapper for Unishox2
 *
 * Usage:
 *   unishox2_runner.exe       Compress stdin to stdout
 *   unishox2_runner.exe -d    Decompress stdin to stdout
 */

#include <stdio.h>
#include <string.h>
#include "unishox2.h"

#ifdef _WIN32
#include <fcntl.h>
#include <io.h>
#endif

/* 1 MB input buffer */
#define BUF_SIZE (1 << 20)

int main(int argc, char **argv) {
    static unsigned char input_buffer[BUF_SIZE];
    static unsigned char output_buffer[BUF_SIZE * 2];

#ifdef _WIN32
    /*
     * Compressed data is binary data.
     * Windows text mode may modify bytes such as 0x0A and 0x1A.
     */
    if (_setmode(_fileno(stdin), _O_BINARY) == -1) {
        fprintf(stderr, "Error: could not set stdin to binary mode.\n");
        return 3;
    }

    if (_setmode(_fileno(stdout), _O_BINARY) == -1) {
        fprintf(stderr, "Error: could not set stdout to binary mode.\n");
        return 3;
    }
#endif

    /* Read input from stdin */
    size_t input_length = fread(
        input_buffer,
        1,
        sizeof(input_buffer),
        stdin
    );

    if (ferror(stdin)) {
        fprintf(stderr, "Error: failed to read input data.\n");
        return 4;
    }

    int output_length;

    if (argc > 1 && strcmp(argv[1], "-d") == 0) {
        /* Decompression mode */
        output_length = unishox2_decompress_simple(
            (const char *) input_buffer,
            (int) input_length,
            (char *) output_buffer
        );
    } else {
        /* Compression mode */
        output_length = unishox2_compress_simple(
            (const char *) input_buffer,
            (int) input_length,
            (char *) output_buffer
        );
    }

    if (output_length < 0) {
        fprintf(stderr, "Error: Unishox2 operation failed.\n");
        return 2;
    }

    size_t bytes_written = fwrite(
        output_buffer,
        1,
        (size_t) output_length,
        stdout
    );

    if (bytes_written != (size_t) output_length) {
        fprintf(stderr, "Error: failed to write output data.\n");
        return 5;
    }

    if (fflush(stdout) != 0) {
        fprintf(stderr, "Error: failed to flush output data.\n");
        return 5;
    }

    return 0;
}
