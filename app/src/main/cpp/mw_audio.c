/*
 * mw_audio.c — midi_waterfall 原生音频引擎（Windows 优先，C11）。
 *
 * 组成：
 *   - miniaudio：输出设备（WASAPI，float32 立体声）；
 *   - TinySoundFont：SF2 合成（可选，无 SF2 时用内置占位音色）；
 *   - 事件调度：按原始歌曲秒（tempo map 已在 Dart 侧折算）排序的事件表，
 *     音频回调内按当前播放头触发 note on/off；
 *   - 播放速度倍率 rate：位置以 song 秒计，每帧推进 rate / samplerate。
 *
 * 线程模型：所有公共入口与音频回调共用 g.mutex；音频回调内不调用 Dart。
 */
#include <math.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#if defined(_WIN32)
#define MW_EXPORT __declspec(dllexport)
#else
#define MW_EXPORT __attribute__((visibility("default")))
#endif

#include "miniaudio.h"
#include "tsf.h"
#include "mw_tsf_bridge.h"

#define MW_PLACEHOLDER_VOICES 48

typedef struct {
    double t;
    int type; /* 1 = note on, 0 = note off */
    int key;
    int vel;
} MwEvent;

typedef struct {
    int active;
    int key;
    int releasing;
    double phase;
    double phase_inc;
    float env;
    float gain;
} MwVoice;

static struct {
    ma_device device;
    int device_ready;
    int mutex_ready;
    ma_mutex mutex;

    tsf* font;
    int preset_index;

    MwEvent* events;
    int event_count;
    int event_cursor;
    double duration;

    double position;
    double rate;
    int playing;

    /* 无锁读取镜像：UI 线程读取位置/状态绝不阻塞音频回调线程 */
    _Atomic double atomic_position;
    _Atomic int atomic_playing;

    /* 预览音：单击/放下音符时发声（暂停状态也可用，不影响播放位置） */
    int preview_key;
    int preview_frames_left;

    int sample_rate;

    MwVoice voices[MW_PLACEHOLDER_VOICES];
} g;

static void mw_note_on_locked(int key, int vel);
static void mw_note_off_locked(int key);
static void mw_seek_locked(double seconds);

static void mw_lock(void) {
    if (g.mutex_ready) ma_mutex_lock(&g.mutex);
}

static void mw_unlock(void) {
    if (g.mutex_ready) ma_mutex_unlock(&g.mutex);
}

/* ---------------- 占位音色（无 SF2 时） ---------------- */

static void mw_voice_on_locked(int key, int vel) {
    for (int i = 0; i < MW_PLACEHOLDER_VOICES; i++) {
        if (g.voices[i].active) continue;
        MwVoice* v = &g.voices[i];
        v->active = 1;
        v->key = key;
        v->releasing = 0;
        v->phase = 0.0;
        v->env = 0.0f;
        v->gain = 0.18f * ((float)vel / 127.0f);
        v->phase_inc = 440.0 * pow(2.0, (key - 69) / 12.0) / (double)g.sample_rate;
        return;
    }
}

static void mw_voice_off_locked(int key) {
    for (int i = 0; i < MW_PLACEHOLDER_VOICES; i++) {
        if (g.voices[i].active && g.voices[i].key == key && !g.voices[i].releasing) {
            g.voices[i].releasing = 1;
        }
    }
}

static void mw_render_placeholder_locked(float* out, ma_uint32 frames) {
    const double two_pi = 6.283185307179586476925286766559;
    for (int vi = 0; vi < MW_PLACEHOLDER_VOICES; vi++) {
        MwVoice* v = &g.voices[vi];
        if (!v->active) continue;
        for (ma_uint32 f = 0; f < frames; f++) {
            double ph = v->phase;
            double s = sin(two_pi * ph) + 0.35 * sin(two_pi * 2.0 * ph) + 0.12 * sin(two_pi * 3.0 * ph);
            float sample = (float)(s * v->env * v->gain);
            out[f * 2] += sample;
            out[f * 2 + 1] += sample;

            v->phase += v->phase_inc;
            if (v->phase >= 1.0) v->phase -= 1.0;

            if (v->releasing) {
                v->env *= 0.9997f;
                if (v->env < 0.0006f) {
                    v->active = 0;
                    break;
                }
            } else {
                v->env += (1.0f - v->env) * 0.012f;
            }
        }
    }
}

/* ---------------- note 事件 ---------------- */

static void mw_note_on_locked(int key, int vel) {
    if (g.font) {
        tsf_note_on(g.font, g.preset_index, key, (float)vel / 127.0f);
    } else {
        mw_voice_on_locked(key, vel);
    }
}

static void mw_note_off_locked(int key) {
    if (g.font) {
        tsf_note_off(g.font, g.preset_index, key);
    } else {
        mw_voice_off_locked(key);
    }
}

/* ---------------- seek / 重建 active 状态 ---------------- */

static void mw_seek_locked(double seconds) {
    if (seconds < 0) seconds = 0;
    if (seconds > g.duration) seconds = g.duration;
    g.position = seconds;
    atomic_store_explicit(&g.atomic_position, g.position, memory_order_relaxed);

    if (g.font) tsf_reset(g.font);
    memset(g.voices, 0, sizeof(g.voices));

    /* 重放该位置上正在发声的音符（按事件顺序模拟 on/off 状态）。 */
    int active[128];
    memset(active, 0, sizeof(active));
    int i = 0;
    while (i < g.event_count && g.events[i].t <= g.position) {
        MwEvent* e = &g.events[i];
        if (e->type == 1) {
            active[e->key] = e->vel;
        } else {
            active[e->key] = 0;
        }
        i++;
    }
    g.event_cursor = i;
    for (int k = 0; k < 128; k++) {
        if (active[k] > 0) mw_note_on_locked(k, active[k]);
    }
}

/* ---------------- 音频回调 ---------------- */

static void mw_data_callback(ma_device* device, void* output, const void* input, ma_uint32 frame_count) {
    (void)device;
    (void)input;
    float* out = (float*)output;

    mw_lock();
    if (!g.playing) {
        if (g.preview_frames_left <= 0) {
            memset(out, 0, (size_t)frame_count * 2 * sizeof(float));
            mw_unlock();
            return;
        }
        /* 预览音（暂停状态下单击/放下音符发声）—— 不推进播放位置 */
        if (g.font) {
            tsf_render_float(g.font, out, (int)frame_count, 0);
        } else {
            memset(out, 0, (size_t)frame_count * 2 * sizeof(float));
            mw_render_placeholder_locked(out, frame_count);
        }
        g.preview_frames_left -= (int)frame_count;
        if (g.preview_frames_left <= 0) mw_note_off_locked(g.preview_key);
        mw_unlock();
        return;
    }

    const double sr = (double)g.sample_rate;
    double t_end = g.position + (double)frame_count * g.rate / sr;
    if (t_end > g.duration) t_end = g.duration;
    if (t_end < g.position) t_end = g.position;

    while (g.event_cursor < g.event_count && g.events[g.event_cursor].t < t_end) {
        MwEvent* e = &g.events[g.event_cursor++];
        if (e->t < g.position) continue; /* 理论上不会发生（seek 时已校正游标） */
        if (e->type == 1) {
            mw_note_on_locked(e->key, e->vel);
        } else {
            mw_note_off_locked(e->key);
        }
    }

    if (g.font) {
        tsf_render_float(g.font, out, (int)frame_count, 0);
    } else {
        memset(out, 0, (size_t)frame_count * 2 * sizeof(float));
        mw_render_placeholder_locked(out, frame_count);
    }

    if (g.preview_frames_left > 0) {
        g.preview_frames_left -= (int)frame_count;
        if (g.preview_frames_left <= 0) mw_note_off_locked(g.preview_key);
    }

    g.position = t_end;
    if (g.position >= g.duration - 1e-9) {
        g.position = g.duration;
        g.playing = 0;
    }
    atomic_store_explicit(&g.atomic_position, g.position, memory_order_relaxed);
    atomic_store_explicit(&g.atomic_playing, g.playing, memory_order_relaxed);
    mw_unlock();
}

/* ---------------- 公共 API（Dart FFI / JNI） ---------------- */

MW_EXPORT int mw_init(int sample_rate) {
    if (g.device_ready) return 0;
    if (!g.mutex_ready) {
        ma_mutex_init(&g.mutex);
        g.mutex_ready = 1;
    }
    g.sample_rate = sample_rate > 0 ? sample_rate : 48000;
    if (g.rate <= 0.0) g.rate = 1.0;
    atomic_store_explicit(&g.atomic_position, g.position, memory_order_relaxed);
    atomic_store_explicit(&g.atomic_playing, g.playing, memory_order_relaxed);

    ma_device_config cfg = ma_device_config_init(ma_device_type_playback);
    cfg.playback.format = ma_format_f32;
    cfg.playback.channels = 2;
    cfg.sampleRate = g.sample_rate;
    /* 移动端防停顿：使用 24ms × 3 缓冲周期与 conservative 性能配置，避免 GC / 切屏时欠载 */
    cfg.periodSizeInMilliseconds = 24;
    cfg.periods = 3;
    cfg.performanceProfile = ma_performance_profile_conservative;
    cfg.dataCallback = mw_data_callback;
    cfg.pUserData = NULL;

    if (ma_device_init(NULL, &cfg, &g.device) != MA_SUCCESS) return -1;
    if (ma_device_start(&g.device) != MA_SUCCESS) {
        ma_device_uninit(&g.device);
        return -2;
    }
    g.device_ready = 1;
    return 0;
}

MW_EXPORT void mw_shutdown(void) {
    if (g.device_ready) {
        ma_device_stop(&g.device);
        ma_device_uninit(&g.device);
        g.device_ready = 0;
    }
    mw_lock();
    free(g.events);
    g.events = NULL;
    g.event_count = 0;
    g.event_cursor = 0;
    if (g.font) {
        tsf_close(g.font);
        g.font = NULL;
    }
    g.playing = 0;
    mw_unlock();
    if (g.mutex_ready) {
        ma_mutex_uninit(&g.mutex);
        g.mutex_ready = 0;
    }
}

MW_EXPORT int mw_load_sf2(const char* path) {
    if (!path) return -10;
    if (!g.mutex_ready) return -11;
    tsf* f = tsf_load_filename(path);
    if (!f) return -1;
    mw_tsf_setup(f, g.sample_rate);
    if (tsf_get_presetcount(f) <= 0) {
        tsf_close(f);
        return -2;
    }
    mw_lock();
    if (g.font) tsf_close(g.font);
    g.font = f;
    g.preset_index = 0;
    mw_seek_locked(g.position);
    mw_unlock();
    return tsf_get_presetcount(f);
}

MW_EXPORT void mw_unload_sf2(void) {
    if (!g.mutex_ready) return;
    mw_lock();
    if (g.font) {
        tsf_close(g.font);
        g.font = NULL;
    }
    mw_seek_locked(g.position);
    mw_unlock();
}

MW_EXPORT int mw_has_font(void) { return g.font != NULL ? 1 : 0; }

MW_EXPORT int mw_preset_count(void) { return g.font ? tsf_get_presetcount(g.font) : 0; }

MW_EXPORT int mw_preset_info(int index, char* name_out, int name_cap, int* bank_out, int* program_out) {
    if (!g.font) return -1;
    const int n = tsf_get_presetcount(g.font);
    if (index < 0 || index >= n) return -2;
    if (name_out && name_cap > 0) {
        const char* nm = tsf_get_presetname(g.font, index);
        if (!nm) nm = "";
        strncpy(name_out, nm, (size_t)name_cap - 1);
        name_out[name_cap - 1] = '\0';
    }
    if (bank_out) *bank_out = mw_tsf_preset_bank(g.font, index);
    if (program_out) *program_out = mw_tsf_preset_program(g.font, index);
    return 0;
}

MW_EXPORT int mw_select_preset(int index) {
    if (!g.font) return -1;
    const int n = tsf_get_presetcount(g.font);
    if (index < 0 || index >= n) return -2;
    mw_lock();
    g.preset_index = index;
    mw_seek_locked(g.position);
    mw_unlock();
    return 0;
}

MW_EXPORT int mw_set_song(const double* t_on, const double* t_off, const int* keys, const int* vels,
                          int count, double duration) {
    if (count < 0) return -1;
    if (count > 0 && (!t_on || !t_off || !keys || !vels)) return -2;
    mw_lock();
    free(g.events);
    g.events = NULL;
    g.event_count = 0;
    g.event_cursor = 0;
    if (count > 0) {
        MwEvent* ev = (MwEvent*)malloc(sizeof(MwEvent) * (size_t)count * 2);
        if (!ev) {
            mw_unlock();
            return -3;
        }
        for (int i = 0; i < count; i++) {
            ev[2 * i].t = t_on[i];
            ev[2 * i].type = 1;
            ev[2 * i].key = keys[i];
            ev[2 * i].vel = vels[i] > 0 ? vels[i] : 1;
            ev[2 * i + 1].t = t_off[i];
            ev[2 * i + 1].type = 0;
            ev[2 * i + 1].key = keys[i];
            ev[2 * i + 1].vel = 0;
        }
        /* 简单插入排序（事件已基本有序时很快；也可改用 qsort 但需比较函数） */
        for (int i = 1; i < count * 2; i++) {
            MwEvent cur = ev[i];
            int j = i - 1;
            while (j >= 0 && (ev[j].t > cur.t || (ev[j].t == cur.t && ev[j].type > cur.type))) {
                ev[j + 1] = ev[j];
                j--;
            }
            ev[j + 1] = cur;
        }
        g.events = ev;
        g.event_count = count * 2;
    }
    g.duration = duration > 0 ? duration : 0.0;
    g.position = 0.0;
    mw_seek_locked(0.0);
    mw_unlock();
    return 0;
}

MW_EXPORT int mw_update_song(const double* t_on, const double* t_off, const int* keys, const int* vels,
                             int count, double duration) {
    /* 同 mw_set_song，但保持当前播放位置（编辑即时生效用）。 */
    if (count < 0) return -1;
    if (count > 0 && (!t_on || !t_off || !keys || !vels)) return -2;
    mw_lock();
    free(g.events);
    g.events = NULL;
    g.event_count = 0;
    g.event_cursor = 0;
    if (count > 0) {
        MwEvent* ev = (MwEvent*)malloc(sizeof(MwEvent) * (size_t)count * 2);
        if (!ev) {
            mw_unlock();
            return -3;
        }
        for (int i = 0; i < count; i++) {
            ev[2 * i].t = t_on[i];
            ev[2 * i].type = 1;
            ev[2 * i].key = keys[i];
            ev[2 * i].vel = vels[i] > 0 ? vels[i] : 1;
            ev[2 * i + 1].t = t_off[i];
            ev[2 * i + 1].type = 0;
            ev[2 * i + 1].key = keys[i];
            ev[2 * i + 1].vel = 0;
        }
        for (int i = 1; i < count * 2; i++) {
            MwEvent cur = ev[i];
            int j = i - 1;
            while (j >= 0 && (ev[j].t > cur.t || (ev[j].t == cur.t && ev[j].type > cur.type))) {
                ev[j + 1] = ev[j];
                j--;
            }
            ev[j + 1] = cur;
        }
        g.events = ev;
        g.event_count = count * 2;
    }
    g.duration = duration > 0 ? duration : 0.0;
    if (g.position > g.duration) g.position = g.duration;
    mw_seek_locked(g.position);
    mw_unlock();
    return 0;
}
MW_EXPORT void mw_preview_note(int key, int vel) {
    if (key < 0 || key > 127) return;
    mw_lock();
    if (g.preview_frames_left > 0) mw_note_off_locked(g.preview_key);
    g.preview_key = key;
    mw_note_on_locked(key, vel <= 0 ? 100 : vel);
    g.preview_frames_left = (int)((double)g.sample_rate * 0.45);
    mw_unlock();
}

MW_EXPORT void mw_play(void) {
    mw_lock();
    if (g.duration > 0 && g.position >= g.duration - 1e-9) mw_seek_locked(0.0);
    g.playing = 1;
    atomic_store_explicit(&g.atomic_position, g.position, memory_order_relaxed);
    atomic_store_explicit(&g.atomic_playing, 1, memory_order_relaxed);
    mw_unlock();
}

MW_EXPORT void mw_pause(void) {
    mw_lock();
    g.playing = 0;
    atomic_store_explicit(&g.atomic_playing, 0, memory_order_relaxed);
    mw_unlock();
}

MW_EXPORT void mw_seek(double seconds) {
    mw_lock();
    mw_seek_locked(seconds);
    atomic_store_explicit(&g.atomic_position, g.position, memory_order_relaxed);
    mw_unlock();
}

MW_EXPORT void mw_set_rate(double rate) {
    if (rate < 0.1) rate = 0.1;
    if (rate > 4.0) rate = 4.0;
    mw_lock();
    g.rate = rate;
    mw_unlock();
}

MW_EXPORT double mw_get_position(void) {
    return atomic_load_explicit(&g.atomic_position, memory_order_relaxed);
}

MW_EXPORT double mw_get_duration(void) { return g.duration; }

MW_EXPORT int mw_is_playing(void) {
    return atomic_load_explicit(&g.atomic_playing, memory_order_relaxed);
}

MW_EXPORT int mw_get_sample_rate(void) { return g.sample_rate; }
