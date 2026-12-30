// Android's text engine for Java on Linux: the calls of ICU's uregex that java.util.regex needs. Built by run.sh with -DN=the version of the
// ICU that is on this computer, whose names end in it.
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#define J(a, b) a##_##b
#define K(a, b) J(a, b)
#define V(x) K(x, N)
typedef uint16_t UChar; typedef int32_t E; typedef struct R R;
extern R* V(uregex_open)(const UChar*,int32_t,uint32_t,void*,E*); extern void V(uregex_close)(R*); extern R* V(uregex_clone)(const R*,E*);
extern void V(uregex_setText)(R*,const UChar*,int32_t,E*); extern int8_t V(uregex_find)(R*,int32_t,E*); extern int8_t V(uregex_findNext)(R*,E*);
extern int8_t V(uregex_matches)(R*,int32_t,E*); extern int8_t V(uregex_lookingAt)(R*,int32_t,E*); extern int32_t V(uregex_groupCount)(R*,E*);
extern int32_t V(uregex_start)(R*,int32_t,E*); extern int32_t V(uregex_end)(R*,int32_t,E*); extern void V(uregex_setRegion)(R*,int32_t,int32_t,E*);
extern void V(uregex_useAnchoringBounds)(R*,int8_t,E*); extern void V(uregex_useTransparentBounds)(R*,int8_t,E*); extern int8_t V(uregex_hitEnd)(const R*,E*);
extern int32_t V(uregex_groupNumberFromCName)(R*,const char*,int32_t,E*); extern const char* V(u_errorName)(E);
typedef struct { R* r; UChar* t; } M;
static void bad(JNIEnv* e, const char* c, E x) { (*e)->ThrowNew(e, (*e)->FindClass(e, c), V(u_errorName)(x)); }
#define ERR "java/lang/IllegalStateException"
JNIEXPORT jlong JNICALL Java_icu_Rx_open(JNIEnv* e, jclass k, jstring p, jint f) { E x = 0; jint n = (*e)->GetStringLength(e, p); const jchar* c = (*e)->GetStringChars(e, p, 0); R* r = V(uregex_open)(c, n, f, 0, &x); (*e)->ReleaseStringChars(e, p, c); if (x > 0) { bad(e, "java/lang/IllegalArgumentException", x); return 0; } return (jlong)(intptr_t) r; }
JNIEXPORT jlong JNICALL Java_icu_Rx_matcher(JNIEnv* e, jclass k, jlong p) { E x = 0; M* m = calloc(1, sizeof(M)); m->r = V(uregex_clone)((R*)(intptr_t) p, &x); if (x > 0) bad(e, ERR, x); return (jlong)(intptr_t) m; }
JNIEXPORT void JNICALL Java_icu_Rx_text(JNIEnv* e, jclass k, jlong a, jstring s) { M* m = (M*)(intptr_t) a; E x = 0; jint n = (*e)->GetStringLength(e, s); UChar* t = malloc((n + 1) * 2); (*e)->GetStringRegion(e, s, 0, n, t); t[n] = 0; V(uregex_setText)(m->r, t, n, &x); free(m->t); m->t = t; if (x > 0) bad(e, ERR, x); }
JNIEXPORT void JNICALL Java_icu_Rx_free(JNIEnv* e, jclass k, jlong a) { M* m = (M*)(intptr_t) a; V(uregex_close)(m->r); free(m->t); free(m); }
JNIEXPORT jboolean JNICALL Java_icu_Rx_go(JNIEnv* e, jclass k, jlong a, jint how, jint at, jintArray to) { M* m = (M*)(intptr_t) a; E x = 0; int8_t ok = how == 0 ? V(uregex_find)(m->r, at, &x) : how == 1 ? V(uregex_findNext)(m->r, &x) : how == 2 ? V(uregex_matches)(m->r, -1, &x) : V(uregex_lookingAt)(m->r, -1, &x); if (x > 0) { bad(e, ERR, x); return 0; }
  if (ok) { jint n = (*e)->GetArrayLength(e, to) / 2; for (jint i = 0; i < n; i++) { jint v[2] = { V(uregex_start)(m->r, i, &x), V(uregex_end)(m->r, i, &x) }; (*e)->SetIntArrayRegion(e, to, i * 2, 2, v); } if (x > 0) bad(e, ERR, x); } return ok; }
JNIEXPORT jint JNICALL Java_icu_Rx_groups(JNIEnv* e, jclass k, jlong a) { E x = 0; return V(uregex_groupCount)(((M*)(intptr_t) a)->r, &x); }
JNIEXPORT void JNICALL Java_icu_Rx_set(JNIEnv* e, jclass k, jlong a, jint from, jint to, jboolean anchor, jboolean clear) { R* r = ((M*)(intptr_t) a)->r; E x = 0; V(uregex_setRegion)(r, from, to, &x); V(uregex_useAnchoringBounds)(r, anchor, &x); V(uregex_useTransparentBounds)(r, clear, &x); if (x > 0) bad(e, ERR, x); }
JNIEXPORT jint JNICALL Java_icu_Rx_named(JNIEnv* e, jclass k, jlong a, jstring s) { E x = 0; const char* c = (*e)->GetStringUTFChars(e, s, 0); jint n = V(uregex_groupNumberFromCName)(((M*)(intptr_t) a)->r, c, -1, &x); (*e)->ReleaseStringUTFChars(e, s, c); return x > 0 ? -1 : n; }
