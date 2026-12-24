package com.lioravrahami.souschef.core.optimizer

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/** The little linear algebra and probability the optimizer needs. Matrices are arrays of rows. */
internal object Algebra {
    /**
     * Lower triangle L with L·Lᵀ = [a] (symmetric, only the lower triangle is read). A matrix that is not quite positive because
     * of rounding is helped along.
     */
    fun cholesky(a: Array<DoubleArray>): Array<DoubleArray> {
        val n = a.size
        val l = Array(n) { DoubleArray(n) }
        for (i in 0 until n) {
            for (j in 0..i) {
                var sum = a[i][j]
                for (k in 0 until j) sum -= l[i][k] * l[j][k]
                l[i][j] = if (i == j) sqrt(max(sum, TINY)) else sum / l[j][j]
            }
        }
        return l
    }

    /** x with L·x = [b]. */
    fun solveLower(l: Array<DoubleArray>, b: DoubleArray): DoubleArray {
        val x = b.copyOf()
        for (i in x.indices) {
            for (k in 0 until i) x[i] -= l[i][k] * x[k]
            x[i] /= l[i][i]
        }
        return x
    }

    /** x with Lᵀ·x = [b]. */
    fun solveUpper(l: Array<DoubleArray>, b: DoubleArray): DoubleArray {
        val x = b.copyOf()
        for (i in x.indices.reversed()) {
            for (k in i + 1 until x.size) x[i] -= l[k][i] * x[k]
            x[i] /= l[i][i]
        }
        return x
    }

    fun solve(l: Array<DoubleArray>, b: DoubleArray): DoubleArray = solveUpper(l, solveLower(l, b))

    fun dot(a: DoubleArray, b: DoubleArray): Double {
        var sum = 0.0
        for (i in a.indices) sum += a[i] * b[i]
        return sum
    }

    /** ln Σ exp(x) without overflow. */
    fun logSum(x: DoubleArray): Double {
        val top = x.maxOrNull() ?: return Double.NEGATIVE_INFINITY
        if (top == Double.NEGATIVE_INFINITY) return top
        var sum = 0.0
        for (v in x) sum += exp(v - top)
        return top + ln(sum)
    }

    fun logMean(x: DoubleArray): Double = logSum(x) - ln(x.size.toDouble())

    /** exp(x), scaled to sum up to 1. */
    fun shares(logs: DoubleArray): DoubleArray {
        val total = logSum(logs)
        return DoubleArray(logs.size) { exp(logs[it] - total) }
    }

    private const val TINY = 1e-12
}
