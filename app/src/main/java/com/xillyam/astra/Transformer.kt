// ASTRA-ENTRAINEMENT
package com.xillyam.astra

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.Arrays
import java.util.Random
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh

class TfCouche(d: Int, f: Int) {
    val ln1g = FloatArray(d)
    val ln1b = FloatArray(d)
    val wqkv = FloatArray(d * 3 * d)
    val bqkv = FloatArray(3 * d)
    val wo = FloatArray(d * d)
    val bo = FloatArray(d)
    val ln2g = FloatArray(d)
    val ln2b = FloatArray(d)
    val w1 = FloatArray(d * f)
    val b1 = FloatArray(f)
    val w2 = FloatArray(f * d)
    val b2 = FloatArray(d)

    fun liste(): List<FloatArray> = listOf(ln1g, ln1b, wqkv, bqkv, wo, bo, ln2g, ln2b, w1, b1, w2, b2)
}

class TfPoids(v: Int, t: Int, d: Int, l: Int, f: Int) {
    val wte = FloatArray(v * d)
    val wpe = FloatArray(t * d)
    val couches = Array(l) { TfCouche(d, f) }
    val lnfg = FloatArray(d)
    val lnfb = FloatArray(d)

    fun liste(): List<FloatArray> {
        val r = ArrayList<FloatArray>()
        r.add(wte)
        r.add(wpe)
        for (c in couches) r.addAll(c.liste())
        r.add(lnfg)
        r.add(lnfb)
        return r
    }
}

/** Une sequence d'apprentissage : x = ce que le modele lit, y = l'octet suivant a deviner. */
class TfSequence(val x: IntArray, val y: IntArray)

/**
 * Petit Transformer (decodeur, comme GPT) qui lit le texte octet par octet.
 * Passe avant, backpropagation et Adam sont ecrits a la main : aucune bibliotheque externe.
 */
class Transformer(val V: Int = 257, val T: Int = 128, val D: Int = 64, val H: Int = 4, val L: Int = 2, val F: Int = 256) {
    val BOS = 256
    private val HD = D / H

    val w = TfPoids(V, T, D, L, F)
    private val g = TfPoids(V, T, D, L, F)
    private val am = TfPoids(V, T, D, L, F)
    private val av = TfPoids(V, T, D, L, F)

    @Volatile var pasTotal = 0L
    private var adamT = 0

    val nbPoids: Int get() = w.liste().sumOf { it.size }

    // ----- tampons de calcul (alloues une seule fois) -----
    private val hs = Array(L + 1) { FloatArray(T * D) }
    private val aA = Array(L) { FloatArray(T * D) }
    private val xh1 = Array(L) { FloatArray(T * D) }
    private val rs1 = Array(L) { FloatArray(T) }
    private val qkv = Array(L) { FloatArray(T * 3 * D) }
    private val pAtt = Array(L) { FloatArray(H * T * T) }
    private val oO = Array(L) { FloatArray(T * D) }
    private val h2 = Array(L) { FloatArray(T * D) }
    private val bB = Array(L) { FloatArray(T * D) }
    private val xh2 = Array(L) { FloatArray(T * D) }
    private val rs2 = Array(L) { FloatArray(T) }
    private val f1 = Array(L) { FloatArray(T * F) }
    private val gG = Array(L) { FloatArray(T * F) }
    private val tmpD = FloatArray(T * D)
    private val zZ = FloatArray(T * D)
    private val xhf = FloatArray(T * D)
    private val rsf = FloatArray(T)
    private val logits = FloatArray(V)

    private val dZ = FloatArray(T * D)
    private val dH = FloatArray(T * D)
    private val dH2 = FloatArray(T * D)
    private val dG = FloatArray(T * F)
    private val dF1 = FloatArray(T * F)
    private val dB = FloatArray(T * D)
    private val dO = FloatArray(T * D)
    private val dQkv = FloatArray(T * 3 * D)
    private val dA = FloatArray(T * D)
    private val dP = FloatArray(T)

    init { initialiser(42L) }

    private fun initialiser(graine: Long) {
        val r = Random(graine)
        fun remplir(a: FloatArray, ecart: Float) { for (i in a.indices) a[i] = (r.nextGaussian() * ecart).toFloat() }
        remplir(w.wte, 0.02f)
        remplir(w.wpe, 0.01f)
        val ecartRes = 0.02f / sqrt(2f * L)
        for (c in w.couches) {
            Arrays.fill(c.ln1g, 1f)
            Arrays.fill(c.ln2g, 1f)
            remplir(c.wqkv, 0.02f)
            remplir(c.wo, ecartRes)
            remplir(c.w1, 0.02f)
            remplir(c.w2, ecartRes)
        }
        Arrays.fill(w.lnfg, 1f)
    }

    // ---------- briques de calcul ----------

    private fun lineaire(x: FloatArray, xo: Int, wm: FloatArray, b: FloatArray, y: FloatArray, yo: Int, nin: Int, nout: Int) {
        for (j in 0 until nout) y[yo + j] = b[j]
        for (i in 0 until nin) {
            val xi = x[xo + i]
            val ro = i * nout
            for (j in 0 until nout) y[yo + j] += xi * wm[ro + j]
        }
    }

    private fun lineaireRetro(
        x: FloatArray, xo: Int, wm: FloatArray, dw: FloatArray, db: FloatArray,
        dy: FloatArray, dyo: Int, dx: FloatArray?, dxo: Int, nin: Int, nout: Int
    ) {
        for (j in 0 until nout) db[j] += dy[dyo + j]
        for (i in 0 until nin) {
            val xi = x[xo + i]
            val ro = i * nout
            var s = 0f
            for (j in 0 until nout) {
                val gj = dy[dyo + j]
                dw[ro + j] += xi * gj
                s += gj * wm[ro + j]
            }
            if (dx != null) dx[dxo + i] += s
        }
    }

    private fun couche(x: FloatArray, xo: Int, gm: FloatArray, bt: FloatArray, y: FloatArray, xhat: FloatArray, rstd: FloatArray, t: Int) {
        var mean = 0f
        for (i in 0 until D) mean += x[xo + i]
        mean /= D
        var vr = 0f
        for (i in 0 until D) {
            val d = x[xo + i] - mean
            vr += d * d
        }
        vr /= D
        val r = 1f / sqrt(vr + 1e-5f)
        rstd[t] = r
        for (i in 0 until D) {
            val xh = (x[xo + i] - mean) * r
            xhat[xo + i] = xh
            y[xo + i] = xh * gm[i] + bt[i]
        }
    }

    private fun coucheRetro(
        dy: FloatArray, yo: Int, xhat: FloatArray, xo: Int, rstd: Float,
        gm: FloatArray, dg: FloatArray, db: FloatArray, dx: FloatArray, dxo: Int
    ) {
        var m1 = 0f
        var m2 = 0f
        for (i in 0 until D) {
            val d = dy[yo + i]
            dg[i] += d * xhat[xo + i]
            db[i] += d
            val dh = d * gm[i]
            m1 += dh
            m2 += dh * xhat[xo + i]
        }
        m1 /= D
        m2 /= D
        for (i in 0 until D) {
            val dh = dy[yo + i] * gm[i]
            dx[dxo + i] += rstd * (dh - m1 - xhat[xo + i] * m2)
        }
    }

    private fun gelu(x: Float): Float {
        val u = 0.7978846f * (x + 0.044715f * x * x * x)
        return 0.5f * x * (1f + tanh(u))
    }

    private fun geluD(x: Float): Float {
        val u = 0.7978846f * (x + 0.044715f * x * x * x)
        val th = tanh(u)
        val du = 0.7978846f * (1f + 3f * 0.044715f * x * x)
        return 0.5f * (1f + th) + 0.5f * x * (1f - th * th) * du
    }

    // ---------- passe avant ----------

    private fun avant(x: IntArray, n: Int) {
        val h0 = hs[0]
        for (t in 0 until n) {
            val eo = x[t] * D
            for (i in 0 until D) h0[t * D + i] = w.wte[eo + i] + w.wpe[t * D + i]
        }
        val scale = 1f / sqrt(HD.toFloat())
        for (l in 0 until L) {
            val c = w.couches[l]
            val hin = hs[l]
            val hout = hs[l + 1]
            for (t in 0 until n) couche(hin, t * D, c.ln1g, c.ln1b, aA[l], xh1[l], rs1[l], t)
            for (t in 0 until n) lineaire(aA[l], t * D, c.wqkv, c.bqkv, qkv[l], t * 3 * D, D, 3 * D)
            val q = qkv[l]
            val p = pAtt[l]
            val o = oO[l]
            for (hh in 0 until H) {
                for (t in 0 until n) {
                    val qo = t * 3 * D + hh * HD
                    val po = (hh * T + t) * T
                    var mx = -1e30f
                    for (u in 0..t) {
                        val ko = u * 3 * D + D + hh * HD
                        var s = 0f
                        for (i in 0 until HD) s += q[qo + i] * q[ko + i]
                        s *= scale
                        p[po + u] = s
                        if (s > mx) mx = s
                    }
                    var sum = 0f
                    for (u in 0..t) {
                        val e = exp(p[po + u] - mx)
                        p[po + u] = e
                        sum += e
                    }
                    val inv = 1f / sum
                    for (u in 0..t) p[po + u] *= inv
                    val oo = t * D + hh * HD
                    for (i in 0 until HD) o[oo + i] = 0f
                    for (u in 0..t) {
                        val pu = p[po + u]
                        val vo = u * 3 * D + 2 * D + hh * HD
                        for (i in 0 until HD) o[oo + i] += pu * q[vo + i]
                    }
                }
            }
            for (t in 0 until n) lineaire(o, t * D, c.wo, c.bo, tmpD, t * D, D, D)
            for (t in 0 until n) for (i in 0 until D) h2[l][t * D + i] = hin[t * D + i] + tmpD[t * D + i]
            for (t in 0 until n) couche(h2[l], t * D, c.ln2g, c.ln2b, bB[l], xh2[l], rs2[l], t)
            for (t in 0 until n) {
                lineaire(bB[l], t * D, c.w1, c.b1, f1[l], t * F, D, F)
                for (j in 0 until F) gG[l][t * F + j] = gelu(f1[l][t * F + j])
            }
            for (t in 0 until n) lineaire(gG[l], t * F, c.w2, c.b2, tmpD, t * D, F, D)
            for (t in 0 until n) for (i in 0 until D) hout[t * D + i] = h2[l][t * D + i] + tmpD[t * D + i]
        }
        for (t in 0 until n) couche(hs[L], t * D, w.lnfg, w.lnfb, zZ, xhf, rsf, t)
    }

    private fun logitsPosition(t: Int) {
        var mx = -1e30f
        for (v in 0 until V) {
            var s = 0f
            val vo = v * D
            for (i in 0 until D) s += zZ[t * D + i] * w.wte[vo + i]
            logits[v] = s
            if (s > mx) mx = s
        }
        var sum = 0f
        for (v in 0 until V) {
            val e = exp(logits[v] - mx)
            logits[v] = e
            sum += e
        }
        val inv = 1f / sum
        for (v in 0 until V) logits[v] *= inv
    }

    private fun zero(a: FloatArray, n: Int) { Arrays.fill(a, 0, n, 0f) }

    // ---------- avant + arriere pour une sequence ; renvoie la somme des pertes ----------

    private fun avantArriere(s: TfSequence, inv: Float): Float {
        val n = s.x.size
        avant(s.x, n)
        zero(dZ, n * D)
        var perte = 0f
        for (t in 0 until n) {
            logitsPosition(t)
            perte += -ln(logits[s.y[t]] + 1e-9f)
            for (v in 0 until V) {
                val gv = (logits[v] - (if (v == s.y[t]) 1f else 0f)) * inv
                val vo = v * D
                for (i in 0 until D) {
                    dZ[t * D + i] += gv * w.wte[vo + i]
                    g.wte[vo + i] += gv * zZ[t * D + i]
                }
            }
        }
        zero(dH, n * D)
        for (t in 0 until n) coucheRetro(dZ, t * D, xhf, t * D, rsf[t], w.lnfg, g.lnfg, g.lnfb, dH, t * D)
        val scale = 1f / sqrt(HD.toFloat())
        for (l in L - 1 downTo 0) {
            val c = w.couches[l]
            val gc = g.couches[l]
            // bloc feed-forward
            zero(dG, n * F)
            for (t in 0 until n) lineaireRetro(gG[l], t * F, c.w2, gc.w2, gc.b2, dH, t * D, dG, t * F, F, D)
            for (k in 0 until n * F) dF1[k] = dG[k] * geluD(f1[l][k])
            zero(dB, n * D)
            for (t in 0 until n) lineaireRetro(bB[l], t * D, c.w1, gc.w1, gc.b1, dF1, t * F, dB, t * D, D, F)
            System.arraycopy(dH, 0, dH2, 0, n * D)
            for (t in 0 until n) coucheRetro(dB, t * D, xh2[l], t * D, rs2[l][t], c.ln2g, gc.ln2g, gc.ln2b, dH2, t * D)
            // projection de l'attention
            zero(dO, n * D)
            for (t in 0 until n) lineaireRetro(oO[l], t * D, c.wo, gc.wo, gc.bo, dH2, t * D, dO, t * D, D, D)
            // attention
            zero(dQkv, n * 3 * D)
            val q = qkv[l]
            val p = pAtt[l]
            for (hh in 0 until H) {
                for (t in 0 until n) {
                    val po = (hh * T + t) * T
                    val oo = t * D + hh * HD
                    var sdp = 0f
                    for (u in 0..t) {
                        val vo = u * 3 * D + 2 * D + hh * HD
                        var dpu = 0f
                        for (i in 0 until HD) dpu += dO[oo + i] * q[vo + i]
                        dP[u] = dpu
                        sdp += p[po + u] * dpu
                        val pu = p[po + u]
                        for (i in 0 until HD) dQkv[vo + i] += pu * dO[oo + i]
                    }
                    val qo = t * 3 * D + hh * HD
                    for (u in 0..t) {
                        val ds = p[po + u] * (dP[u] - sdp) * scale
                        val ko = u * 3 * D + D + hh * HD
                        for (i in 0 until HD) {
                            dQkv[qo + i] += ds * q[ko + i]
                            dQkv[ko + i] += ds * q[qo + i]
                        }
                    }
                }
            }
            zero(dA, n * D)
            for (t in 0 until n) lineaireRetro(aA[l], t * D, c.wqkv, gc.wqkv, gc.bqkv, dQkv, t * 3 * D, dA, t * D, D, 3 * D)
            System.arraycopy(dH2, 0, dH, 0, n * D)
            for (t in 0 until n) coucheRetro(dA, t * D, xh1[l], t * D, rs1[l][t], c.ln1g, gc.ln1g, gc.ln1b, dH, t * D)
        }
        for (t in 0 until n) {
            val eo = s.x[t] * D
            for (i in 0 until D) {
                g.wte[eo + i] += dH[t * D + i]
                g.wpe[t * D + i] += dH[t * D + i]
            }
        }
        return perte
    }

    /** Un pas d'apprentissage sur un mini-batch : backpropagation puis Adam. Renvoie la perte moyenne par octet. */
    fun pas(lot: List<TfSequence>): Float {
        for (a in g.liste()) Arrays.fill(a, 0f)
        var total = 0
        for (s in lot) total += s.x.size
        if (total == 0) return 0f
        val inv = 1f / total
        var perte = 0f
        for (s in lot) perte += avantArriere(s, inv)
        perte /= total
        if (perte.isNaN() || perte.isInfinite()) return perte
        adam()
        pasTotal++
        return perte
    }

    private fun adam() {
        val gl = g.liste()
        var norme = 0.0
        for (a in gl) for (x in a) norme += (x * x).toDouble()
        val n = sqrt(norme).toFloat()
        val coupe = if (n > 1f) 1f / n else 1f
        adamT++
        val lr = 0.002f * min(1f, adamT / 50f)
        val b1c = (1.0 - Math.pow(0.9, adamT.toDouble())).toFloat()
        val b2c = (1.0 - Math.pow(0.999, adamT.toDouble())).toFloat()
        val pl = w.liste()
        val ml = am.liste()
        val vl = av.liste()
        for (k in pl.indices) {
            val p = pl[k]
            val gk = gl[k]
            val m = ml[k]
            val v = vl[k]
            for (i in p.indices) {
                val gi = gk[i] * coupe
                m[i] = 0.9f * m[i] + 0.1f * gi
                v[i] = 0.999f * v[i] + 0.001f * gi * gi
                p[i] -= lr * (m[i] / b1c) / (sqrt(v[i] / b2c) + 1e-8f)
            }
        }
    }

    // ---------- generation (echantillon pour voir ce qu'il a appris) ----------

    fun generer(prompt: String, nbMax: Int, temperature: Float): String {
        val rnd = Random(System.nanoTime())
        val ids = ArrayList<Int>()
        ids.add(BOS)
        for (b in prompt.toByteArray(Charsets.UTF_8)) ids.add(b.toInt() and 0xFF)
        val sortie = ByteArrayOutputStream()
        for (k in 0 until nbMax) {
            val debut = max(0, ids.size - T)
            val ctx = IntArray(ids.size - debut) { ids[debut + it] }
            avant(ctx, ctx.size)
            logitsPosition(ctx.size - 1)
            // logitsPosition donne deja les probabilites ; on les re-ponderent par la temperature
            var somme = 0.0
            val pr = DoubleArray(V)
            for (v in 0 until V) {
                pr[v] = Math.pow(max(logits[v], 1e-9f).toDouble(), 1.0 / temperature)
                somme += pr[v]
            }
            var tirage = rnd.nextDouble() * somme
            var choisi = V - 1
            for (v in 0 until V) {
                tirage -= pr[v]
                if (tirage <= 0.0) { choisi = v; break }
            }
            if (choisi == BOS) break
            ids.add(choisi)
            sortie.write(choisi)
        }
        return String(sortie.toByteArray(), Charsets.UTF_8).replace("\uFFFD", "").replace(Regex("\\s+"), " ").trim()
    }

    // ---------- sauvegarde / chargement ----------

    fun ecrire(out: DataOutputStream) {
        out.writeInt(0x41535452)
        out.writeInt(V); out.writeInt(T); out.writeInt(D); out.writeInt(H); out.writeInt(L); out.writeInt(F)
        out.writeLong(pasTotal)
        out.writeInt(adamT)
        for (a in w.liste()) for (x in a) out.writeFloat(x)
        for (a in am.liste()) for (x in a) out.writeFloat(x)
        for (a in av.liste()) for (x in a) out.writeFloat(x)
        out.writeInt(0x464E4F4B)
    }

    /** Lit un checkpoint ; false si le fichier est incomplet ou d'une autre taille. */
    fun lire(inp: DataInputStream): Boolean {
        if (inp.readInt() != 0x41535452) return false
        if (inp.readInt() != V || inp.readInt() != T || inp.readInt() != D || inp.readInt() != H ||
            inp.readInt() != L || inp.readInt() != F) return false
        pasTotal = inp.readLong()
        adamT = inp.readInt()
        for (a in w.liste()) for (i in a.indices) a[i] = inp.readFloat()
        for (a in am.liste()) for (i in a.indices) a[i] = inp.readFloat()
        for (a in av.liste()) for (i in a.indices) a[i] = inp.readFloat()
        return inp.readInt() == 0x464E4F4B
    }
}
