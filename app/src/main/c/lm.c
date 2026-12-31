/*
 * The bridge between com.jubayed.baithak.core.brain.Lm and Google's LiteRT-LM (liblitert-lm.so, Apache 2.0).
 *
 * It needs nothing but Java's jni.h, the library's own C functions and one from the phone's linker, so that tools/lm.sh
 * can build it with an ordinary clang and without Android's NDK: no memory of its own, no C library. What the model writes
 * goes into a buffer that Java owns; Java looks there every few hundredths of a second, so no thread of the library ever
 * has to call into Java.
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


/*
 * The screen comes first.
 *
 * Left to itself the library asks the driver of the graphics chip for the highest speed there is, for a place level with
 * the screen's own, and then keeps the chip busy for minutes without a gap. The phone gets hot, and everything on it
 * stutters, however strong it is. The library has settings for this and no way to reach them from outside, but it looks up
 * every function of the driver by its name, through one pointer. That pointer is turned to [found] here, which hands
 * out the driver's own functions, with three small differences: the work gets the lowest place in the chip's queue, the chip
 * chooses its speed itself, and after every short piece of work there is a rest, as long as [ease] says. What is reckoned
 * stays the same to the last bit. Where any of this cannot be done, the library works as it always did.
 */
typedef struct { __UINT32_TYPE__ type, flags; __UINT64_TYPE__ offset, at, real, size, room, align; } Part;
typedef struct { __UINT64_TYPE__ base; const char *name; const Part *parts; __UINT16_TYPE__ count; } Module;
typedef struct { __INT64_TYPE__ tag; __UINT64_TYPE__ value; } Entry;
typedef struct { __UINT64_TYPE__ at, info; __INT64_TYPE__ more; } Fix;
typedef struct { __UINT32_TYPE__ name; unsigned char info, other; __UINT16_TYPE__ where; __UINT64_TYPE__ value, size; } Name;
extern int dl_iterate_phdr(int (*)(const Module *, __SIZE_TYPE__, void *), void *) __attribute__((weak));

/* Three things only the system itself can do. */
static long ask(long n, long a, long b, long c) {
#ifdef __aarch64__
    register long x8 __asm__("x8") = n, x0 __asm__("x0") = a, x1 __asm__("x1") = b, x2 __asm__("x2") = c;
    __asm__ volatile("svc 0" : "+r"(x0) : "r"(x8), "r"(x1), "r"(x2) : "memory", "cc"); return x0;
#else
    long r; __asm__ volatile("syscall" : "=a"(r) : "a"(n), "D"(a), "S"(b), "d"(c) : "rcx", "r11", "memory"); return r;
#endif
}
#ifdef __aarch64__
enum { PROTECT = 226, SLEEP = 101, CLOCK = 113, SLOT_A = 1026, SLOT_B = 1025 };
#else
enum { PROTECT = 10, SLEEP = 35, CLOCK = 228, SLOT_A = 7, SLOT_B = 6 };
#endif
static long now(void) { long t[2] = {0, 0}; ask(CLOCK, 1, (long)t, 0); return t[0] * 1000000 + t[1] / 1000; } /* millionths of a second */
static void rest(long us) { long t[2] = {us / 1000000, us % 1000000 * 1000}; ask(SLEEP, (long)t, 0, 0); }
static int same(const char *a, const char *b) { while (*a && *a == *b) { a++; b++; } return *a == *b; }
static int within(const char *all, const char *one) { for (; *all; all++) { const char *a = all, *b = one; while (*b && *a == *b) { a++; b++; } if (!*b) return 1; } return 0; }

typedef P (*Find)(P, const char *);
static Find look_up; static P context, apart; static char can[16384];
static P (*new_context)(const long *, unsigned, const P *, P, P, int *); static int (*about)(P, unsigned, __SIZE_TYPE__, P, __SIZE_TYPE__ *); static int (*speed)(P, unsigned); static int (*finish)(P);
static P (*by_name)(const char *), (*by_name_for)(P, const char *); static P (*new_record)(P, int *);
static int (*run)(P, P, unsigned, const __SIZE_TYPE__ *, const __SIZE_TYPE__ *, const __SIZE_TYPE__ *, unsigned, const P *, P *);
static int (*play)(P, P, __SIZE_TYPE__, const void *, __SIZE_TYPE__, const void *, __SIZE_TYPE__, const void *, __SIZE_TYPE__, const void *, unsigned, const P *, P *);
/* What was reached: 1 the pointer was turned, 2 the lowest place, 4 the chip chooses its speed. */
static int won;
/* [gap] sixteenths of rest for the work before them, less than none for a pause; [piece] how long a piece of work is, in millionths of a second; [hurry] which speed is asked for: 0 the chip's choice, 1 a low one. */
static int gap, piece = 60000, hurry, hurried = -1, leave; static long since, few = 64, done_in; static long busy, idle;
enum { SPEED = 0x40C2, FREE = 0x40C4, LOW = 0x40C5, PLACE = 0x40C9, LAST = 0x40CC, CAN = 0x1030 };

static void pace_chip(void) { int h = __atomic_load_n(&hurry, __ATOMIC_RELAXED); if (h != hurried && context && speed) { hurried = h; if (!speed(context, h ? LOW : FREE)) won |= 4; } }
/* Before the chip gets its next piece: is it time for a rest? Whatever it still has is finished first, or it would work through the rest. */
static void breathe(P queue) {
    int g = __atomic_load_n(&gap, __ATOMIC_RELAXED); if (!g || !finish || queue == apart || (g < 0 && __atomic_load_n(&leave, __ATOMIC_ACQUIRE))) return;
    /* Short pieces mean that somebody looks at the screen. Where the driver gives no lower place, it needs at least every other moment for itself. */
    if (g > 0 && g < 16 && !(won & 2) && piece < 20000) g = 16;
    if (!since) { since = now(); done_in = 0; return; }
    if (g > 0 && ++done_in < few && now() - since < piece) return;
    if (finish(queue)) { gap = 0; return; }
    pace_chip(); long worked = now() - since; if (worked < 1) worked = 1; busy += worked;
    /* As many calls go into the next piece as fit the time a piece may take. */
    long n = done_in * piece / worked; few = n < 1 ? 1 : n > few * 2 ? few * 2 : n > 100000 ? 100000 : n;
    long from = now(); long left = worked * (g > 0 ? g : 0) / 16; if (left > 400000) left = 400000;
    if (left > 0) rest(left);
    while (__atomic_load_n(&gap, __ATOMIC_ACQUIRE) < 0 && !__atomic_load_n(&leave, __ATOMIC_ACQUIRE)) rest(100000);
    since = now(); idle += since - from; done_in = 0;
}
static int our_run(P q, P k, unsigned d, const __SIZE_TYPE__ *o, const __SIZE_TYPE__ *g, const __SIZE_TYPE__ *l, unsigned n, const P *w, P *e) { breathe(q); return run(q, k, d, o, g, l, n, w, e); }
static int our_play(P q, P r, __SIZE_TYPE__ a, const void *b, __SIZE_TYPE__ c, const void *d, __SIZE_TYPE__ e, const void *f, __SIZE_TYPE__ g, const void *h, unsigned n, const P *w, P *v) { breathe(q); return play(q, r, a, b, c, d, e, f, g, h, n, w, v); }
/* What is only recorded for later is not run, and there is nothing to finish. */
static P our_record(P q, int *e) { apart = q; return new_record(q, e); }
static int our_speed(P c, unsigned h) { (void)h; if (!speed) return 0; context = c; hurried = -1; pace_chip(); return 0; }
static P our_context(const long *p, unsigned n, const P *of, P tell, P me, int *e) {
    static long q[32]; int k = 0, has = 0; P c = 0;
    for (; p && p[k] && k < 24; k += 2) { q[k] = p[k]; q[k + 1] = p[k + 1]; if (p[k] == PLACE) { q[k + 1] = LAST; has |= 1; } if (p[k] == SPEED) { q[k + 1] = FREE; has |= 2; } }
    can[0] = 0; if (about && n && of) { about(of[0], CAN, sizeof can - 1, can, 0); can[sizeof can - 1] = 0; }
    if (k < 24 && !(has & 1) && within(can, "cl_qcom_priority_hint")) { q[k++] = PLACE; q[k++] = LAST; has |= 1; }
    if (k < 24 && !(has & 2) && within(can, "cl_qcom_perf_hint")) { q[k++] = SPEED; q[k++] = FREE; has |= 2; }
    q[k] = 0; if (has && k < 28) c = new_context(q, n, of, tell, me, e);
    if (c) won |= (has & 1 ? 2 : 0) | (has & 2 ? 4 : 0); else c = new_context(p, n, of, tell, me, e);
    context = c; hurried = 0; return c;
}
static P our_name(const char *name) { P f = by_name(name); if (f && same(name, "clSetPerfHintQCOM")) { *(P *)&speed = f; return (P)our_speed; } return f; }
static P our_name_for(P on, const char *name) { P f = by_name_for(on, name); if (f && same(name, "clSetPerfHintQCOM")) { *(P *)&speed = f; return (P)our_speed; } return f; }
/* The driver's function of this name, or ours in its stead. */
static P found(P lib, const char *name) {
    if (!lib || lib == (P)-1 || !name || name[0] != 'c' || name[1] != 'l') __attribute__((musttail)) return look_up(lib, name);
    P f = look_up(lib, name); if (!f) return f;
#define OURS(what, into, ours) if (same(name, what)) { *(P *)&into = f; return (P)ours; }
    if (same(name, "clCreateContext")) { *(P *)&about = look_up(lib, "clGetDeviceInfo"); *(P *)&finish = look_up(lib, "clFinish"); if (!speed) *(P *)&speed = look_up(lib, "clSetPerfHintQCOM"); }
    OURS("clCreateContext", new_context, our_context) OURS("clEnqueueNDRangeKernel", run, our_run) OURS("clEnqueueRecordingQCOM", play, our_play) OURS("clNewRecordingQCOM", new_record, our_record)
    OURS("clSetPerfHintQCOM", speed, our_speed) OURS("clGetExtensionFunctionAddress", by_name, our_name) OURS("clGetExtensionFunctionAddressForPlatform", by_name_for, our_name_for)
    return f;
}
/* The place in a module at [base] where it keeps the address of the function [name], or 0. */
static P *slot(__UINT64_TYPE__ base, const Entry *d, const char *name) {
    __UINT64_TYPE__ v[25] = {0}; for (; d->tag; d++) if (d->tag > 0 && d->tag < 25) v[d->tag] = d->value;
#define AT(i) (v[i] && v[i] < base ? v[i] + base : v[i])
    const Name *names = (const Name *)AT(6); const char *text = (const char *)AT(5); if (!names || !text) return 0;
    for (int t = 0; t < 2; t++) { const Fix *f = (const Fix *)(t ? AT(7) : AT(23)); __UINT64_TYPE__ n = v[t ? 8 : 2] / sizeof(Fix); if (!f) continue;
        for (; n--; f++) { __UINT32_TYPE__ kind = (__UINT32_TYPE__)f->info; if ((kind == SLOT_A || kind == SLOT_B) && same(text + names[f->info >> 32].name, name)) return (P *)(base + f->at); } }
    return 0;
}
static int module(const Module *m, __SIZE_TYPE__ size, void *to) {
    (void)size; __UINT64_TYPE__ me = (__UINT64_TYPE__)(P)litert_lm_engine_create; const Entry *d = 0; int it = 0; __UINT64_TYPE__ shut_from = 0, shut_to = 0;
    for (int i = 0; i < m->count; i++) { const Part *p = m->parts + i; __UINT64_TYPE__ a = m->base + p->at; if (p->type == 1 && me >= a && me < a + p->room) it = 1; if (p->type == 2) d = (const Entry *)a; if (p->type == 0x6474e552) { shut_from = a; shut_to = a + p->room; } }
    if (!it) return 0; P *s = d ? slot(m->base, d, "dlsym") : 0; if (!s || !*s) return 1;
    long page = (long)s & ~16383L; int closed = (__UINT64_TYPE__)s >= shut_from && (__UINT64_TYPE__)s < shut_to;
    if (ask(PROTECT, page, 16384, 3)) return 1;
    *(P *)&look_up = *s; *s = (P)found; *(int *)to = 1; if (closed) ask(PROTECT, page, 16384, 1); return 1;
}
static void first(void) { static int tried; if (tried) return; tried = 1; if (dl_iterate_phdr) { int ok = 0; dl_iterate_phdr(module, &ok); won |= ok; } }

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
    if (m && b && b[0] == 'g') first();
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
    P sp = 0, sc = 0, cc = 0, a = 0; int r = 0; (void)c; since = 0; __atomic_store_n(&leave, 0, __ATOMIC_RELEASE);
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
JNIEXPORT void JNICALL Java_com_jubayed_baithak_core_brain_Lm_stop(JNIEnv *e, jclass c) { (void)e; (void)c; __atomic_store_n(&leave, 1, __ATOMIC_RELEASE); if (talk) litert_lm_conversation_cancel_process(talk); }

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
JNIEXPORT void JNICALL Java_com_jubayed_baithak_core_brain_Lm_shut(JNIEnv *e, jclass c) { (void)e; (void)c; __atomic_store_n(&leave, 1, __ATOMIC_RELEASE); if (talk) { litert_lm_conversation_cancel_process(talk); litert_lm_conversation_delete(talk); talk = 0; } if (engine) { litert_lm_engine_delete(engine); engine = 0; } }
/* How much the graphics chip rests: [rests] sixteenths of the time it worked, less than none for a pause until it is told otherwise; after [ms] of work each time; and whether it is asked to go slow. */
JNIEXPORT void JNICALL Java_com_jubayed_baithak_core_brain_Lm_ease(JNIEnv *e, jclass c, jint rests, jint ms, jboolean slow) { (void)e; (void)c; __atomic_store_n(&hurry, slow ? 1 : 0, __ATOMIC_RELAXED); __atomic_store_n(&piece, (ms < 4 ? 4 : ms > 500 ? 500 : ms) * 1000, __ATOMIC_RELAXED); __atomic_store_n(&gap, rests, __ATOMIC_RELEASE); }
/* Whether the screen comes first: 1 the driver's functions go through here, 2 the notes have the lowest place, 4 the chip chooses its own speed; and in the upper half how many hundredths of the time it has rested. */
JNIEXPORT jlong JNICALL Java_com_jubayed_baithak_core_brain_Lm_eased(JNIEnv *e, jclass c) { (void)e; (void)c; long all = busy + idle; return ((jlong)(all > 0 ? idle * 100 / all : 0) << 32) | won; }
