/* TinySoundFont + stb_vorbis 单实现单元（C）。
 * tsf.h 只有在同编译单元见过 stb_vorbis 头时才会启用 OGG 采样解码。 */
#include "third_party/stb_vorbis.c"

#define TSF_IMPLEMENTATION
#include "third_party/tsf.h"

#include "mw_tsf_bridge.h"

int mw_tsf_setup(tsf* f, int sample_rate) {
    tsf_set_output(f, TSF_STEREO_INTERLEAVED, sample_rate, 0.0f);
    return tsf_set_max_voices(f, 192); /* 平衡多采样钢琴复音与移动端音频回调实时性，防止爆音/停顿 */
}

int mw_tsf_preset_bank(const tsf* f, int index) {
    if (!f || index < 0 || index >= f->presetNum) return 0;
    return (int)f->presets[index].bank;
}

int mw_tsf_preset_program(const tsf* f, int index) {
    if (!f || index < 0 || index >= f->presetNum) return 0;
    return (int)f->presets[index].preset;
}
