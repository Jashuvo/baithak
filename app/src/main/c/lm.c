/*
 * The bridge between com.jubayed.baithak.core.brain.Lm and Google's LiteRT-LM (liblitert-lm.so, Apache 2.0).
 *
 * It needs nothing but Java's jni.h and the library's own C functions, so that tools/lm.sh can build it with an ordinary
 * clang and without Android's NDK: no memory of its own, no C library. What the model writes goes into a buffer that Java
 * owns; Java looks there every few hundredths of a second, so no thread of the library ever has to call into Java.
 *
 * One model at a time, one answer at a time: Lm sees to that.
 */
#include <jni.h>

typedef void *P;
/* From LiteRT-LM's c/engine.h, as its own Python package (litert_lm/_ffi.py) declares them. 0 is success. */
extern int litert_lm_engine_settings_create(const char *, const char *, const char *, const char *, P *), litert_lm_engine_settings_set_max_num_tokens(P, int), litert_lm_engine_settings_set_num_threads(P, int),
    litert_lm_engine_settings_set_cache_dir(P, const char *), litert_lm_engine_settings_enable_benchmark(P), litert_lm_engine_settings_set_speculative_decoding_config(P, P), litert_lm_engine_create(P, P *),
    litert_lm_speculative_decoding_config_create(P *), litert_lm_speculative_decoding_config_set_mode(P, int), litert_lm_sampler_params_create(int, P *), litert_lm_sampler_params_set_top_k(P, int),
    litert_lm_sampler_params_set_top_p(P, float), litert_lm_sampler_params_set_temperature(P, float), litert_lm_sampler_params_set_seed(P, int), litert_lm_session_config_create(P *),
    litert_lm_session_config_set_sampler_params(P, P), litert_lm_conversation_config_create(P *), litert_lm_conversation_config_set_session_config(P, P), litert_lm_conversation_config_set_system_message(P, const char *), litert_lm_conversation_config_set_messages(P, const char *), litert_lm_conversation_create(P, P, P *),
    litert_lm_conversation_optional_args_create(P *), litert_lm_conversation_optional_args_set_max_output_tokens(P, int),
    litert_lm_conversation_send_message_stream(P, const char *, const char *, P, void (*)(P, P), P), litert_lm_conversation_get_benchmark_info(P, P *), litert_lm_benchmark_info_get_num_prefill_turns(P, __SIZE_TYPE__ *),
    litert_lm_benchmark_info_get_num_decode_turns(P, __SIZE_TYPE__ *), litert_lm_benchmark_info_get_prefill_token_count_at(P, __SIZE_TYPE__, __SIZE_TYPE__ *), litert_lm_benchmark_info_get_decode_token_count_at(P, __SIZE_TYPE__, __SIZE_TYPE__ *),
    litert_lm_benchmark_info_get_prefill_tokens_per_sec_at(P, __SIZE_TYPE__, double *), litert_lm_benchmark_info_get_decode_tokens_per_sec_at(P, __SIZE_TYPE__, double *), litert_lm_stream_chunk_get_text(P, const char **),
    litert_lm_stream_chunk_get_error(P, const char **), litert_lm_stream_chunk_is_final(P, _Bool *), litert_lm_set_min_log_level(int), litert_lm_conversation_cancel_process(P);
extern void litert_lm_engine_settings_delete(P), litert_lm_engine_delete(P), litert_lm_speculative_decoding_config_delete(P), litert_lm_sampler_params_delete(P), litert_lm_session_config_delete(P), litert_lm_conversation_config_delete(P),
    litert_lm_conversation_delete(P), litert_lm_conversation_optional_args_delete(P), litert_lm_benchmark_info_delete(P), litert_lm_clear_last_error(void);
extern const char *litert_lm_get_last_error_message(void);

static P engine, talk;
static char *out; static long room; static long used; static int state; /* 0 it writes, 1 done, 2 went wrong, 3 the buffer is full */

/* What the library says, copied to where Java reads it. The length is told last, so Java never sees half a piece. */
static void put(const char *s) {
    long n = used; if (!out || !s) return;
    for (; *s; s++) { if (n + 1 >= room) { __atomic_store_n(&state, 3, __ATOMIC_RELEASE); return; } out[n++] = *s; }
    out[n++] = '\n'; __atomic_store_n(&used, n, __ATOMIC_RELEASE);
}
static void heard(P me, P chunk) {
    const char *s = 0; _Bool last = 0; (void)me;
    if (!litert_lm_stream_chunk_get_error(chunk, &s) && s && *s) { put(s); __atomic_store_n(&state, 2, __ATOMIC_RELEASE); return; }
    s = 0; if (!litert_lm_stream_chunk_get_text(chunk, &s) && s && *s) put(s);
    if (!litert_lm_stream_chunk_is_final(chunk, &last) && last) { int was = 0; __atomic_compare_exchange_n(&state, &was, 1, 0, __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE); }
}
static char *bytes(JNIEnv *e, jbyteArray a) { return a ? (char *)(*e)->GetByteArrayElements(e, a, 0) : 0; }
static void back(JNIEnv *e, jbyteArray a, char *s) { if (a && s) (*e)->ReleaseByteArrayElements(e, a, (jbyte *)s, JNI_ABORT); }

/* All text comes as bytes that end in a zero, because JNI's own strings are not quite UTF-8. */
JNIEXPORT jint JNICALL Java_com_jubayed_baithak_core_brain_Lm_open(JNIEnv *e, jclass c, jbyteArray model, jbyteArray on, jbyteArray cache, jint threads, jint tokens, jint ahead) {
    char *m = bytes(e, model), *b = bytes(e, on), *d = bytes(e, cache); P s = 0, x = 0; (void)c;
    litert_lm_clear_last_error(); litert_lm_set_min_log_level(3); int r = litert_lm_engine_settings_create(m, b, 0, 0, &s);
    if (!r && threads > 0) r = litert_lm_engine_settings_set_num_threads(s, threads);
    if (!r) r = litert_lm_engine_settings_set_max_num_tokens(s, tokens);
    if (!r && d) r = litert_lm_engine_settings_set_cache_dir(s, d);
    if (!r) litert_lm_engine_settings_enable_benchmark(s);
    if (!r && !litert_lm_speculative_decoding_config_create(&x)) { litert_lm_speculative_decoding_config_set_mode(x, ahead); litert_lm_engine_settings_set_speculative_decoding_config(s, x); litert_lm_speculative_decoding_config_delete(x); }
    if (!r) r = litert_lm_engine_create(s, &engine);
    if (s) litert_lm_engine_settings_delete(s);
    back(e, model, m); back(e, on, b); back(e, cache, d); return r;
}

/* Begins an answer. With [system] a new talk is begun, after what was [said] in it before, if anything; without, the question goes on from the last one, and nothing is read twice. */
JNIEXPORT jint JNICALL Java_com_jubayed_baithak_core_brain_Lm_ask(JNIEnv *e, jclass c, jbyteArray system, jbyteArray said, jbyteArray message, jint most, jobject to) {
    P sp = 0, sc = 0, cc = 0, a = 0; int r = 0; (void)c;
    litert_lm_clear_last_error(); out = (*e)->GetDirectBufferAddress(e, to); room = (*e)->GetDirectBufferCapacity(e, to); __atomic_store_n(&used, 0, __ATOMIC_RELEASE); __atomic_store_n(&state, 0, __ATOMIC_RELEASE);
    if (system) {
        char *s = bytes(e, system); if (talk) { litert_lm_conversation_delete(talk); talk = 0; }
        r = litert_lm_sampler_params_create(2, &sp);
        if (!r) { litert_lm_sampler_params_set_top_k(sp, 40); litert_lm_sampler_params_set_top_p(sp, .9f); litert_lm_sampler_params_set_temperature(sp, .2f); litert_lm_sampler_params_set_seed(sp, 7); r = litert_lm_session_config_create(&sc); }
        if (!r) r = litert_lm_session_config_set_sampler_params(sc, sp);
        if (!r) r = litert_lm_conversation_config_create(&cc);
        if (!r) r = litert_lm_conversation_config_set_session_config(cc, sc);
        if (!r) r = litert_lm_conversation_config_set_system_message(cc, s);
        if (!r && said) { char *b = bytes(e, said); r = litert_lm_conversation_config_set_messages(cc, b); back(e, said, b); }
        if (!r) r = litert_lm_conversation_create(engine, cc, &talk);
        if (cc) litert_lm_conversation_config_delete(cc);
        if (sc) litert_lm_session_config_delete(sc);
        if (sp) litert_lm_sampler_params_delete(sp);
        back(e, system, s);
    }
    if (!r) r = litert_lm_conversation_optional_args_create(&a);
    if (!r) r = litert_lm_conversation_optional_args_set_max_output_tokens(a, most);
    if (!r) { char *m = bytes(e, message); r = litert_lm_conversation_send_message_stream(talk, m, "{}", a, heard, 0); back(e, message, m); }
    if (a) litert_lm_conversation_optional_args_delete(a);
    return r;
}

/* How many bytes are there, and in the upper half whether it still writes. */
JNIEXPORT jlong JNICALL Java_com_jubayed_baithak_core_brain_Lm_look(JNIEnv *e, jclass c) { int s = __atomic_load_n(&state, __ATOMIC_ACQUIRE); (void)e; (void)c; return ((jlong)s << 32) | __atomic_load_n(&used, __ATOMIC_ACQUIRE); }
JNIEXPORT void JNICALL Java_com_jubayed_baithak_core_brain_Lm_stop(JNIEnv *e, jclass c) { (void)e; (void)c; if (talk) litert_lm_conversation_cancel_process(talk); }

/* Tokens read, how many a second, tokens written, how many a second: of the last answer. */
JNIEXPORT void JNICALL Java_com_jubayed_baithak_core_brain_Lm_pace(JNIEnv *e, jclass c, jdoubleArray to) {
    P i = 0; double v[4] = {0, 0, 0, 0}; __SIZE_TYPE__ n = 0, k = 0; (void)c;
    if (talk && !litert_lm_conversation_get_benchmark_info(talk, &i)) {
        if (!litert_lm_benchmark_info_get_num_prefill_turns(i, &n) && n) { if (!litert_lm_benchmark_info_get_prefill_token_count_at(i, n - 1, &k)) v[0] = (double)k; litert_lm_benchmark_info_get_prefill_tokens_per_sec_at(i, n - 1, &v[1]); }
        if (!litert_lm_benchmark_info_get_num_decode_turns(i, &n) && n) { if (!litert_lm_benchmark_info_get_decode_token_count_at(i, n - 1, &k)) v[2] = (double)k; litert_lm_benchmark_info_get_decode_tokens_per_sec_at(i, n - 1, &v[3]); }
        litert_lm_benchmark_info_delete(i);
    }
    (*e)->SetDoubleArrayRegion(e, to, 0, 4, v);
}
/* What went wrong last, in the library's own words. */
JNIEXPORT jstring JNICALL Java_com_jubayed_baithak_core_brain_Lm_wrong(JNIEnv *e, jclass c) { const char *s = litert_lm_get_last_error_message(); (void)c; return (*e)->NewStringUTF(e, s ? s : ""); }
JNIEXPORT void JNICALL Java_com_jubayed_baithak_core_brain_Lm_shut(JNIEnv *e, jclass c) { (void)e; (void)c; if (talk) { litert_lm_conversation_cancel_process(talk); litert_lm_conversation_delete(talk); talk = 0; } if (engine) { litert_lm_engine_delete(engine); engine = 0; } }
