/* TSF 桥接：结构体/枚举只在 TSF_IMPLEMENTATION 单元里可见，
 * 这里给 mw_audio.c 暴露少量访问函数。 */
#ifndef MW_TSF_BRIDGE_H
#define MW_TSF_BRIDGE_H

typedef struct tsf tsf;

/* 配置输出（立体声交错 float，采样率），设置最大发声数；返回 1 = 成功。 */
int mw_tsf_setup(tsf* f, int sample_rate);

int mw_tsf_preset_bank(const tsf* f, int index);
int mw_tsf_preset_program(const tsf* f, int index);

#endif
