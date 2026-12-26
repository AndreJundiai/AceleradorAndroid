package com.acelerador.android.diag

/** Funções em C++ (app/src/main/cpp/diagnostico.cpp). */
object Native {
    val available: Boolean = try { System.loadLibrary("diagnostico"); true } catch (_: UnsatisfiedLinkError) { false }

    external fun alloc(bytes: Int): Long
    external fun free(address: Long, bytes: Int)
    external fun fill(address: Long, bytes: Int, mode: Int, seed: Long)
    external fun verify(address: Long, bytes: Int, mode: Int, seed: Long): Long
    external fun flipBit(address: Long, word: Int)
    external fun dropFileCache(fd: Int): Boolean
    external fun cpuWork(iterations: Int): LongArray
}
