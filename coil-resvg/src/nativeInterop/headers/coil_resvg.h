#ifndef COIL_RESVG_H
#define COIL_RESVG_H

#include <stdint.h>

typedef struct CoilResvgRenderer CoilResvgRenderer;
typedef struct CoilResvgResult CoilResvgResult;

/* Input bytes are borrowed only for this call. On failure, returns NULL and
 * writes an owned UTF-8 error (release with coil_resvg_error_free).
 * All other handles must be live handles returned by this library.
 * Calls using the same renderer must not race with renderer_free. */
CoilResvgRenderer *coil_resvg_renderer_new(const uint8_t *data, uint64_t len, char **error);
void coil_resvg_renderer_size(const CoilResvgRenderer *renderer, float *width, float *height);
CoilResvgResult *coil_resvg_renderer_render(const CoilResvgRenderer *renderer,
    uint32_t width, uint32_t height, uint8_t encode_png, char **error);
void coil_resvg_renderer_free(CoilResvgRenderer *renderer);

void coil_resvg_result_size(const CoilResvgResult *result, uint32_t *width, uint32_t *height);
/* kind=0: premultiplied RGBA8888; kind=1: optional PNG (NULL when absent).
 * Returned bytes are borrowed until result_free. Copy before freeing. */
const uint8_t *coil_resvg_result_data(const CoilResvgResult *result, uint8_t kind, uint64_t *len);
void coil_resvg_result_free(CoilResvgResult *result);
void coil_resvg_error_free(char *error);

#endif
