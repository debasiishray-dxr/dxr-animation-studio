package studio.dxr.animation.d3

import com.squareup.moshi.JsonClass
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val RAD_TO_DEG = (180.0 / PI).toFloat()

@JsonClass(generateAdapter = true)
data class Vec3(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
) {
    operator fun plus(other: Vec3): Vec3 = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3): Vec3 = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scalar: Float): Vec3 = Vec3(x * scalar, y * scalar, z * scalar)

    fun dot(other: Vec3): Float = x * other.x + y * other.y + z * other.z

    fun cross(other: Vec3): Vec3 = Vec3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x,
    )

    fun lengthSquared(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSquared())

    fun normalized(): Vec3 {
        val len = length()
        return if (len < 1e-6f) Vec3(0f, 0f, 0f) else Vec3(x / len, y / len, z / len)
    }

    fun lerp(target: Vec3, t: Float): Vec3 = Vec3(
        x + (target.x - x) * t,
        y + (target.y - y) * t,
        z + (target.z - z) * t,
    )

    fun distanceTo(other: Vec3): Float = (this - other).length()

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val ONE = Vec3(1f, 1f, 1f)
        val UP = Vec3(0f, 1f, 0f)
    }
}

@JsonClass(generateAdapter = true)
data class Quat(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val w: Float = 1f,
) {
    fun normalized(): Quat {
        val len = sqrt(x * x + y * y + z * z + w * w)
        return if (len < 1e-6f) IDENTITY else Quat(x / len, y / len, z / len, w / len)
    }

    operator fun times(other: Quat): Quat = Quat(
        x = w * other.x + x * other.w + y * other.z - z * other.y,
        y = w * other.y - x * other.z + y * other.w + z * other.x,
        z = w * other.z + x * other.y - y * other.x + z * other.w,
        w = w * other.w - x * other.x - y * other.y - z * other.z,
    )

    fun toEulerDeg(): Vec3 {
        val sinrCosp = 2f * (w * x + y * z)
        val cosrCosp = 1f - 2f * (x * x + y * y)
        val rx = atan2(sinrCosp, cosrCosp)

        val sinp = 2f * (w * y - z * x)
        val ry = if (abs(sinp) >= 1f) {
            if (sinp >= 0f) (PI / 2.0).toFloat() else -(PI / 2.0).toFloat()
        } else {
            asin(sinp.coerceIn(-1f, 1f))
        }

        val sinyCosp = 2f * (w * z + x * y)
        val cosyCosp = 1f - 2f * (y * y + z * z)
        val rz = atan2(sinyCosp, cosyCosp)

        return Vec3(rx * RAD_TO_DEG, ry * RAD_TO_DEG, rz * RAD_TO_DEG)
    }

    fun rotate(v: Vec3): Vec3 {
        val qv = Vec3(x, y, z)
        val t = qv.cross(v) * 2f
        return v + (t * w) + qv.cross(t)
    }

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        /**
         * Intrinsic Z-Y-X / standard glTF XYZ Euler conversion in degrees.
         */
        fun fromEulerDeg(xDeg: Float, yDeg: Float, zDeg: Float): Quat {
            val hx = (xDeg * DEG_TO_RAD) * 0.5f
            val hy = (yDeg * DEG_TO_RAD) * 0.5f
            val hz = (zDeg * DEG_TO_RAD) * 0.5f
            val cx = cos(hx)
            val sx = sin(hx)
            val cy = cos(hy)
            val sy = sin(hy)
            val cz = cos(hz)
            val sz = sin(hz)
            return Quat(
                x = sx * cy * cz - cx * sy * sz,
                y = cx * sy * cz + sx * cy * sz,
                z = cx * cy * sz - sx * sy * cz,
                w = cx * cy * cz + sx * sy * sz,
            ).normalized()
        }

        fun fromEulerDeg(euler: Vec3): Quat = fromEulerDeg(euler.x, euler.y, euler.z)

        fun slerp(a: Quat, b: Quat, t: Float): Quat {
            val u = t.coerceIn(0f, 1f)
            val qa = a.normalized()
            var qb = b.normalized()
            var dot = qa.x * qb.x + qa.y * qb.y + qa.z * qb.z + qa.w * qb.w
            if (dot < 0f) {
                dot = -dot
                qb = Quat(-qb.x, -qb.y, -qb.z, -qb.w)
            }
            if (dot > 0.9995f) {
                return Quat(
                    qa.x + (qb.x - qa.x) * u,
                    qa.y + (qb.y - qa.y) * u,
                    qa.z + (qb.z - qa.z) * u,
                    qa.w + (qb.w - qa.w) * u,
                ).normalized()
            }
            val theta0 = acos(dot.coerceIn(-1f, 1f))
            val theta = theta0 * u
            val sinTheta = sin(theta)
            val sinTheta0 = sin(theta0)
            val s0 = cos(theta) - dot * sinTheta / sinTheta0
            val s1 = sinTheta / sinTheta0
            return Quat(
                s0 * qa.x + s1 * qb.x,
                s0 * qa.y + s1 * qb.y,
                s0 * qa.z + s1 * qb.z,
                s0 * qa.w + s1 * qb.w,
            ).normalized()
        }
    }
}

/**
 * Column-major 4x4 matrix matching glTF 2.0 and Google Filament conventions.
 * Index = col * 4 + row.
 */
class Mat4(val m: FloatArray = FloatArray(16).apply { this[0] = 1f; this[5] = 1f; this[10] = 1f; this[15] = 1f }) {

    init {
        require(m.size == 16) { "Mat4 requires exactly 16 floats" }
    }

    operator fun times(other: Mat4): Mat4 {
        val out = FloatArray(16)
        val a = m
        val b = other.m
        for (col in 0..3) {
            val b0 = b[col * 4]
            val b1 = b[col * 4 + 1]
            val b2 = b[col * 4 + 2]
            val b3 = b[col * 4 + 3]
            out[col * 4] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
            out[col * 4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
            out[col * 4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
            out[col * 4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
        }
        return Mat4(out)
    }

    fun transformPoint(p: Vec3): Vec3 {
        val x = m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12]
        val y = m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13]
        val z = m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14]
        val w = m[3] * p.x + m[7] * p.y + m[11] * p.z + m[15]
        return if (abs(w) > 1e-6f && abs(w - 1f) > 1e-6f) Vec3(x / w, y / w, z / w) else Vec3(x, y, z)
    }

    fun transformVector(v: Vec3): Vec3 = Vec3(
        m[0] * v.x + m[4] * v.y + m[8] * v.z,
        m[1] * v.x + m[5] * v.y + m[9] * v.z,
        m[2] * v.x + m[6] * v.y + m[10] * v.z,
    )

    fun translation(): Vec3 = Vec3(m[12], m[13], m[14])

    fun toDoubleArray(): DoubleArray = DoubleArray(16) { m[it].toDouble() }

    fun toFloatArrayCopy(): FloatArray = m.copyOf()

    fun invert(): Mat4? {
        val inv = FloatArray(16)
        val a = m
        inv[0] = a[5] * a[10] * a[15] - a[5] * a[11] * a[14] - a[9] * a[6] * a[15] + a[9] * a[7] * a[14] + a[13] * a[6] * a[11] - a[13] * a[7] * a[10]
        inv[4] = -a[4] * a[10] * a[15] + a[4] * a[11] * a[14] + a[8] * a[6] * a[15] - a[8] * a[7] * a[14] - a[12] * a[6] * a[11] + a[12] * a[7] * a[10]
        inv[8] = a[4] * a[9] * a[15] - a[4] * a[11] * a[13] - a[8] * a[5] * a[15] + a[8] * a[7] * a[13] + a[12] * a[5] * a[11] - a[12] * a[7] * a[9]
        inv[12] = -a[4] * a[9] * a[14] + a[4] * a[10] * a[13] + a[8] * a[5] * a[14] - a[8] * a[6] * a[13] - a[12] * a[5] * a[10] + a[12] * a[6] * a[9]
        inv[1] = -a[1] * a[10] * a[15] + a[1] * a[11] * a[14] + a[9] * a[2] * a[15] - a[9] * a[3] * a[14] - a[13] * a[2] * a[11] + a[13] * a[3] * a[10]
        inv[5] = a[0] * a[10] * a[15] - a[0] * a[11] * a[14] - a[8] * a[2] * a[15] + a[8] * a[3] * a[14] + a[12] * a[2] * a[11] - a[12] * a[3] * a[10]
        inv[9] = -a[0] * a[9] * a[15] + a[0] * a[11] * a[13] + a[8] * a[1] * a[15] - a[8] * a[3] * a[13] - a[12] * a[1] * a[11] + a[12] * a[3] * a[9]
        inv[13] = a[0] * a[9] * a[14] - a[0] * a[10] * a[13] - a[8] * a[1] * a[14] + a[8] * a[2] * a[13] + a[12] * a[1] * a[10] - a[12] * a[2] * a[9]
        inv[2] = a[1] * a[6] * a[15] - a[1] * a[7] * a[14] - a[5] * a[2] * a[15] + a[5] * a[3] * a[14] + a[13] * a[2] * a[7] - a[13] * a[3] * a[6]
        inv[6] = -a[0] * a[6] * a[15] + a[0] * a[7] * a[14] + a[4] * a[2] * a[15] - a[4] * a[3] * a[14] - a[12] * a[2] * a[7] + a[12] * a[3] * a[6]
        inv[10] = a[0] * a[5] * a[15] - a[0] * a[7] * a[13] - a[4] * a[1] * a[15] + a[4] * a[3] * a[13] + a[12] * a[1] * a[7] - a[12] * a[3] * a[5]
        inv[14] = -a[0] * a[5] * a[14] + a[0] * a[6] * a[13] + a[4] * a[1] * a[14] - a[4] * a[2] * a[13] - a[12] * a[1] * a[6] + a[12] * a[2] * a[5]
        inv[3] = -a[1] * a[6] * a[11] + a[1] * a[7] * a[10] + a[5] * a[2] * a[11] - a[5] * a[3] * a[10] - a[9] * a[2] * a[7] + a[9] * a[3] * a[6]
        inv[7] = a[0] * a[6] * a[11] - a[0] * a[7] * a[10] - a[4] * a[2] * a[11] + a[4] * a[3] * a[10] + a[8] * a[2] * a[7] - a[8] * a[3] * a[6]
        inv[11] = -a[0] * a[5] * a[11] + a[0] * a[7] * a[9] + a[4] * a[1] * a[11] - a[4] * a[3] * a[9] - a[8] * a[1] * a[7] + a[8] * a[3] * a[5]
        inv[15] = a[0] * a[5] * a[10] - a[0] * a[6] * a[9] - a[4] * a[1] * a[10] + a[4] * a[2] * a[9] + a[8] * a[1] * a[6] - a[8] * a[2] * a[5]

        val det = a[0] * inv[0] + a[1] * inv[4] + a[2] * inv[8] + a[3] * inv[12]
        if (abs(det) < 1e-8f) return null
        val invDet = 1f / det
        for (i in 0..15) inv[i] *= invDet
        return Mat4(inv)
    }

    override fun equals(other: Any?): Boolean = other is Mat4 && m.contentEquals(other.m)
    override fun hashCode(): Int = m.contentHashCode()

    companion object {
        val IDENTITY = Mat4()

        fun trs(translation: Vec3, rotation: Quat, scale: Vec3 = Vec3.ONE): Mat4 {
            val q = rotation.normalized()
            val xx = q.x * q.x
            val yy = q.y * q.y
            val zz = q.z * q.z
            val xy = q.x * q.y
            val xz = q.x * q.z
            val yz = q.y * q.z
            val wx = q.w * q.x
            val wy = q.w * q.y
            val wz = q.w * q.z
            return Mat4(
                floatArrayOf(
                    (1f - 2f * (yy + zz)) * scale.x,
                    (2f * (xy + wz)) * scale.x,
                    (2f * (xz - wy)) * scale.x,
                    0f,
                    (2f * (xy - wz)) * scale.y,
                    (1f - 2f * (xx + zz)) * scale.y,
                    (2f * (yz + wx)) * scale.y,
                    0f,
                    (2f * (xz + wy)) * scale.z,
                    (2f * (yz - wx)) * scale.z,
                    (1f - 2f * (xx + yy)) * scale.z,
                    0f,
                    translation.x,
                    translation.y,
                    translation.z,
                    1f,
                ),
            )
        }

        fun trsEulerDeg(translation: Vec3, rotDeg: Vec3, scale: Vec3 = Vec3.ONE): Mat4 =
            trs(translation, Quat.fromEulerDeg(rotDeg), scale)

        fun lookAt(eye: Vec3, target: Vec3, up: Vec3 = Vec3.UP): Mat4 {
            val f = (target - eye).normalized()
            val s = f.cross(up.normalized()).normalized()
            val u = s.cross(f)
            return Mat4(
                floatArrayOf(
                    s.x, u.x, -f.x, 0f,
                    s.y, u.y, -f.y, 0f,
                    s.z, u.z, -f.z, 0f,
                    -s.dot(eye), -u.dot(eye), f.dot(eye), 1f,
                ),
            )
        }

        fun perspective(fovYDeg: Float, aspect: Float, near: Float, far: Float): Mat4 {
            val f = 1f / tan((fovYDeg * DEG_TO_RAD) * 0.5f).coerceAtLeast(1e-4f)
            val safeAspect = aspect.coerceAtLeast(0.05f)
            val nf = 1f / (near - far)
            return Mat4(
                floatArrayOf(
                    f / safeAspect, 0f, 0f, 0f,
                    0f, f, 0f, 0f,
                    0f, 0f, (far + near) * nf, -1f,
                    0f, 0f, (2f * far * near) * nf, 0f,
                ),
            )
        }

        fun ortho(left: Float, right: Float, bottom: Float, top: Float, near: Float, far: Float): Mat4 {
            val lr = 1f / (left - right)
            val bt = 1f / (bottom - top)
            val nf = 1f / (near - far)
            return Mat4(
                floatArrayOf(
                    -2f * lr, 0f, 0f, 0f,
                    0f, -2f * bt, 0f, 0f,
                    0f, 0f, 2f * nf, 0f,
                    (left + right) * lr, (top + bottom) * bt, (far + near) * nf, 1f,
                ),
            )
        }
    }
}
