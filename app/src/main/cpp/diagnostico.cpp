// Partes que precisam de código nativo: memória fora do Java, cache de disco e teste de CPU.
#include <jni.h>
#include <fcntl.h>
#include <stdint.h>
#include <sys/mman.h>
#include <time.h>

namespace {

// Padrão de cada palavra. Os modos cobrem bits presos em 0 ou 1, vizinhos e erros de endereço.
inline uint64_t pattern(int mode, uint64_t index, uint64_t seed) {
    switch (mode) {
        case 0: return 0x0000000000000000ULL;
        case 1: return 0xFFFFFFFFFFFFFFFFULL;
        case 2: return (index & 1) ? 0xAAAAAAAAAAAAAAAAULL : 0x5555555555555555ULL;
        case 3: return 1ULL << (index & 63);
        default: {
            uint64_t z = seed + index * 0x9E3779B97F4A7C15ULL;
            z = (z ^ (z >> 30)) * 0xBF58476D1CE4E5B9ULL;
            z = (z ^ (z >> 27)) * 0x94D049BB133111EBULL;
            return z ^ (z >> 31);
        }
    }
}

inline volatile uint64_t *words(jlong address) {
    return reinterpret_cast<volatile uint64_t *>(static_cast<uintptr_t>(address));
}

}  // namespace

#define NATIVE(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_acelerador_android_diag_Native_##name

NATIVE(jlong, alloc)(JNIEnv *, jobject, jint bytes) {
    void *p = mmap(nullptr, static_cast<size_t>(bytes), PROT_READ | PROT_WRITE,
                   MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    return p == MAP_FAILED ? 0 : static_cast<jlong>(reinterpret_cast<uintptr_t>(p));
}

NATIVE(void, free)(JNIEnv *, jobject, jlong address, jint bytes) {
    munmap(reinterpret_cast<void *>(static_cast<uintptr_t>(address)), static_cast<size_t>(bytes));
}

NATIVE(void, fill)(JNIEnv *, jobject, jlong address, jint bytes, jint mode, jlong seed) {
    volatile uint64_t *w = words(address);
    const uint64_t n = static_cast<uint64_t>(bytes) / 8;
    for (uint64_t i = 0; i < n; i++) w[i] = pattern(mode, i, static_cast<uint64_t>(seed));
}

// Devolve quantas palavras de 64 bits voltaram diferentes do que foi gravado.
NATIVE(jlong, verify)(JNIEnv *, jobject, jlong address, jint bytes, jint mode, jlong seed) {
    volatile uint64_t *w = words(address);
    const uint64_t n = static_cast<uint64_t>(bytes) / 8;
    jlong bad = 0;
    for (uint64_t i = 0; i < n; i++) {
        if (w[i] != pattern(mode, i, static_cast<uint64_t>(seed))) bad++;
    }
    return bad;
}

// Inverte um bit de propósito. Usado só no autoteste, para provar que o verificador acusa erro.
NATIVE(void, flipBit)(JNIEnv *, jobject, jlong address, jint word) {
    volatile uint64_t *w = words(address);
    w[word] = w[word] ^ 1ULL;
}

// Tira o arquivo do cache em RAM, para a leitura seguinte vir mesmo do armazenamento.
NATIVE(jboolean, dropFileCache)(JNIEnv *, jobject, jint fd) {
    return posix_fadvise(fd, 0, 0, POSIX_FADV_DONTNEED) == 0;
}

// Carga fixa de inteiros e ponto flutuante. Devolve {nanossegundos, soma de conferência}.
NATIVE(jlongArray, cpuWork)(JNIEnv *env, jobject, jint iterations) {
    timespec a{}, b{};
    clock_gettime(CLOCK_MONOTONIC, &a);
    uint64_t x = 88172645463325252ULL, sum = 0;
    double f = 1.0;
    for (jint i = 0; i < iterations; i++) {
        x ^= x << 13; x ^= x >> 7; x ^= x << 17;
        f = f * 1.0000001 + static_cast<double>(x & 0xFF) * 1e-9;
        if (f > 1000.0) f = 1.0;
        sum += x ^ static_cast<uint64_t>(f * 1048576.0);
    }
    clock_gettime(CLOCK_MONOTONIC, &b);
    jlong out[2] = {(b.tv_sec - a.tv_sec) * 1000000000LL + (b.tv_nsec - a.tv_nsec), static_cast<jlong>(sum)};
    jlongArray r = env->NewLongArray(2);
    if (r != nullptr) env->SetLongArrayRegion(r, 0, 2, out);
    return r;
}
