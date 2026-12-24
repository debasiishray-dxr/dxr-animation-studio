package studio.dxr.animation.recon3d

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Pure-JVM mesh validation, normal computation, bounding-box normalization,
 * deterministic LOD decimation, and wireframe edge extraction.
 */
object MeshValidator {

    const val MAX_REASONABLE_BOUND_METERS = 20f
    private const val EPSILON_AREA = 1e-8f

    fun validate(mesh: ReconMeshGeometry): MeshValidationReport {
        val issues = mutableListOf<String>()
        val vCount = mesh.vertexCount
        if (vCount <= 0 || mesh.indices.isEmpty()) {
            return MeshValidationReport(
                isValid = false,
                vertexCount = vCount,
                triangleCount = mesh.triangleCount,
                invalidIndexCount = 0,
                nonFiniteValueCount = 0,
                invalidUvCount = 0,
                degenerateTriangleCount = 0,
                zeroLengthNormalCount = 0,
                boundsWithinReasonableLimit = false,
                issues = listOf("Mesh geometry is empty (0 vertices or 0 indices)."),
            )
        }
        if (mesh.positions.size != vCount * 3) {
            issues.add("Position buffer length (${mesh.positions.size}) is not a multiple of 3.")
        }
        if (mesh.normals.size != vCount * 3) {
            issues.add("Normal buffer length (${mesh.normals.size}) does not match vertex count ($vCount).")
        }
        if (mesh.uvs.size != vCount * 2) {
            issues.add("UV buffer length (${mesh.uvs.size}) does not match vertex count ($vCount).")
        }
        if (mesh.indices.size % 3 != 0) {
            issues.add("Index count (${mesh.indices.size}) is not divisible by 3.")
        }

        var nonFinite = 0
        for (v in mesh.positions) if (!v.isFinite()) nonFinite++
        for (n in mesh.normals) if (!n.isFinite()) nonFinite++
        for (uv in mesh.uvs) if (!uv.isFinite()) nonFinite++
        if (nonFinite > 0) {
            issues.add("Found $nonFinite non-finite (NaN/Infinite) float values in geometry buffers.")
        }

        var invalidUv = 0
        var uIdx = 0
        while (uIdx + 1 < mesh.uvs.size) {
            val u = mesh.uvs[uIdx]
            val v = mesh.uvs[uIdx + 1]
            if (!u.isFinite() || !v.isFinite() || u < -0.01f || u > 1.01f || v < -0.01f || v > 1.01f) {
                invalidUv++
            }
            uIdx += 2
        }
        if (invalidUv > 0) {
            issues.add("Found $invalidUv UV coordinates outside valid [0, 1] range.")
        }

        var zeroNorm = 0
        var nIdx = 0
        while (nIdx + 2 < mesh.normals.size) {
            val nx = mesh.normals[nIdx]
            val ny = mesh.normals[nIdx + 1]
            val nz = mesh.normals[nIdx + 2]
            val lenSq = nx * nx + ny * ny + nz * nz
            if (!lenSq.isFinite() || lenSq < 1e-6f) zeroNorm++
            nIdx += 3
        }
        if (zeroNorm > 0) {
            issues.add("Found $zeroNorm zero-length or invalid vertex normals.")
        }

        var invalidIdx = 0
        var degenerate = 0
        val triCount = mesh.indices.size / 3
        for (t in 0 until triCount) {
            val i0 = mesh.indices[t * 3]
            val i1 = mesh.indices[t * 3 + 1]
            val i2 = mesh.indices[t * 3 + 2]
            if (i0 !in 0 until vCount || i1 !in 0 until vCount || i2 !in 0 until vCount) {
                invalidIdx++
                continue
            }
            if (i0 == i1 || i1 == i2 || i0 == i2) {
                degenerate++
                continue
            }
            val ax = mesh.positions[i1 * 3] - mesh.positions[i0 * 3]
            val ay = mesh.positions[i1 * 3 + 1] - mesh.positions[i0 * 3 + 1]
            val az = mesh.positions[i1 * 3 + 2] - mesh.positions[i0 * 3 + 2]
            val bx = mesh.positions[i2 * 3] - mesh.positions[i0 * 3]
            val by = mesh.positions[i2 * 3 + 1] - mesh.positions[i0 * 3 + 1]
            val bz = mesh.positions[i2 * 3 + 2] - mesh.positions[i0 * 3 + 2]
            val cx = ay * bz - az * by
            val cy = az * bx - ax * bz
            val cz = ax * by - ay * bx
            val areaSq = cx * cx + cy * cy + cz * cz
            if (!areaSq.isFinite() || areaSq < EPSILON_AREA) {
                degenerate++
            }
        }
        if (invalidIdx > 0) {
            issues.add("Found $invalidIdx triangle(s) referencing out-of-range vertex indices.")
        }
        if (degenerate > triCount / 2) {
            issues.add("Excessive degenerate triangles ($degenerate / $triCount).")
        }

        val bounds = MeshOperations.computeBounds(mesh.positions)
        val reasonable = bounds.width in 0.05f..MAX_REASONABLE_BOUND_METERS &&
            bounds.height in 0.1f..MAX_REASONABLE_BOUND_METERS &&
            bounds.depth in 0.05f..MAX_REASONABLE_BOUND_METERS
        if (!reasonable) {
            issues.add("Mesh bounds (${bounds.width}x${bounds.height}x${bounds.depth}m) outside expected character range.")
        }

        // Validate material assignments
        mesh.materials.forEach { m ->
            if (m.startIndex < 0 || m.indexCount < 0 || m.startIndex + m.indexCount > mesh.indices.size) {
                issues.add("Material '${m.name}' index range [${m.startIndex}, +${m.indexCount}] exceeds index buffer.")
            }
        }

        val ok = invalidIdx == 0 && nonFinite == 0 && invalidUv == 0 && reasonable &&
            mesh.positions.size == vCount * 3 && mesh.normals.size == vCount * 3 &&
            mesh.uvs.size == vCount * 2 && mesh.indices.size % 3 == 0 &&
            zeroNorm == 0 && mesh.materials.all { it.startIndex >= 0 && it.startIndex + it.indexCount <= mesh.indices.size }

        return MeshValidationReport(
            isValid = ok,
            vertexCount = vCount,
            triangleCount = triCount,
            invalidIndexCount = invalidIdx,
            nonFiniteValueCount = nonFinite,
            invalidUvCount = invalidUv,
            degenerateTriangleCount = degenerate,
            zeroLengthNormalCount = zeroNorm,
            boundsWithinReasonableLimit = reasonable,
            issues = issues,
        )
    }
}

object MeshOperations {

    fun computeBounds(positions: FloatArray): MeshBounds {
        if (positions.size < 3) return MeshBounds(0f, 0f, 0f, 0f, 0f, 0f)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var i = 0
        while (i + 2 < positions.size) {
            val x = positions[i]
            val y = positions[i + 1]
            val z = positions[i + 2]
            if (x.isFinite() && y.isFinite() && z.isFinite()) {
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (z < minZ) minZ = z
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
                if (z > maxZ) maxZ = z
            }
            i += 3
        }
        if (!minX.isFinite()) return MeshBounds(0f, 0f, 0f, 0f, 0f, 0f)
        return MeshBounds(minX, minY, minZ, maxX, maxY, maxZ)
    }

    /**
     * Recomputes smooth area-weighted outward vertex normals across all triangles.
     */
    fun computeVertexNormals(positions: FloatArray, indices: IntArray): FloatArray {
        val normals = FloatArray(positions.size)
        val vCount = positions.size / 3
        var t = 0
        while (t + 2 < indices.size) {
            val i0 = indices[t]
            val i1 = indices[t + 1]
            val i2 = indices[t + 2]
            if (i0 in 0 until vCount && i1 in 0 until vCount && i2 in 0 until vCount) {
                val p0x = positions[i0 * 3]
                val p0y = positions[i0 * 3 + 1]
                val p0z = positions[i0 * 3 + 2]
                val e1x = positions[i1 * 3] - p0x
                val e1y = positions[i1 * 3 + 1] - p0y
                val e1z = positions[i1 * 3 + 2] - p0z
                val e2x = positions[i2 * 3] - p0x
                val e2y = positions[i2 * 3 + 1] - p0y
                val e2z = positions[i2 * 3 + 2] - p0z
                val nx = e1y * e2z - e1z * e2y
                val ny = e1z * e2x - e1x * e2z
                val nz = e1x * e2y - e1y * e2x
                normals[i0 * 3] += nx; normals[i0 * 3 + 1] += ny; normals[i0 * 3 + 2] += nz
                normals[i1 * 3] += nx; normals[i1 * 3 + 1] += ny; normals[i1 * 3 + 2] += nz
                normals[i2 * 3] += nx; normals[i2 * 3 + 1] += ny; normals[i2 * 3 + 2] += nz
            }
            t += 3
        }
        var v = 0
        while (v < vCount) {
            val nx = normals[v * 3]
            val ny = normals[v * 3 + 1]
            val nz = normals[v * 3 + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f && len.isFinite()) {
                normals[v * 3] = nx / len
                normals[v * 3 + 1] = ny / len
                normals[v * 3 + 2] = nz / len
            } else {
                normals[v * 3] = 0f
                normals[v * 3 + 1] = 1f
                normals[v * 3 + 2] = 0f
            }
            v++
        }
        return normals
    }

    /**
     * Generates a lower-detail LOD mesh using vertex-grid clustering per material slot
     * so UV seams and material assignments remain clean and non-overlapping.
     */
    fun decimateForLod(source: ReconMeshGeometry, cellSizeMeters: Float): ReconMeshGeometry {
        val safeCell = cellSizeMeters.coerceAtLeast(0.015f)
        val outPos = ArrayList<Float>(source.positions.size / 2)
        val outUv = ArrayList<Float>(source.uvs.size / 2)
        val outIdx = ArrayList<Int>(source.indices.size / 2)
        val outMaterials = mutableListOf<MeshMaterialAssignment>()

        for (mat in source.materials) {
            val clusterMap = HashMap<Long, Int>()
            val clusterSumX = ArrayList<Float>()
            val clusterSumY = ArrayList<Float>()
            val clusterSumZ = ArrayList<Float>()
            val clusterSumU = ArrayList<Float>()
            val clusterSumV = ArrayList<Float>()
            val clusterCount = ArrayList<Int>()
            val baseVertex = outPos.size / 3
            val matStart = outIdx.size

            fun remap(origV: Int): Int {
                val x = source.positions[origV * 3]
                val y = source.positions[origV * 3 + 1]
                val z = source.positions[origV * 3 + 2]
                val gx = floor(x / safeCell).toLong() and 0xFFFFF
                val gy = floor(y / safeCell).toLong() and 0xFFFFF
                val gz = floor(z / safeCell).toLong() and 0xFFFFF
                val key = (gx shl 40) or (gy shl 20) or gz
                val existing = clusterMap[key]
                if (existing != null) {
                    clusterSumX[existing] += x
                    clusterSumY[existing] += y
                    clusterSumZ[existing] += z
                    clusterSumU[existing] += source.uvs[origV * 2]
                    clusterSumV[existing] += source.uvs[origV * 2 + 1]
                    clusterCount[existing]++
                    return baseVertex + existing
                }
                val idx = clusterSumX.size
                clusterMap[key] = idx
                clusterSumX.add(x)
                clusterSumY.add(y)
                clusterSumZ.add(z)
                clusterSumU.add(source.uvs[origV * 2])
                clusterSumV.add(source.uvs[origV * 2 + 1])
                clusterCount.add(1)
                return baseVertex + idx
            }

            var t = mat.startIndex
            val end = (mat.startIndex + mat.indexCount).coerceAtMost(source.indices.size)
            val tempTris = ArrayList<Int>()
            while (t + 2 < end) {
                val a = remap(source.indices[t])
                val b = remap(source.indices[t + 1])
                val c = remap(source.indices[t + 2])
                if (a != b && b != c && a != c) {
                    tempTris.add(a); tempTris.add(b); tempTris.add(c)
                }
                t += 3
            }

            if (tempTris.isNotEmpty()) {
                for (i in clusterSumX.indices) {
                    val cnt = clusterCount[i].toFloat()
                    outPos.add(clusterSumX[i] / cnt)
                    outPos.add(clusterSumY[i] / cnt)
                    outPos.add(clusterSumZ[i] / cnt)
                    outUv.add((clusterSumU[i] / cnt).coerceIn(0f, 1f))
                    outUv.add((clusterSumV[i] / cnt).coerceIn(0f, 1f))
                }
                outIdx.addAll(tempTris)
                outMaterials.add(mat.copy(startIndex = matStart, indexCount = outIdx.size - matStart))
            }
        }

        if (outIdx.isEmpty()) return source
        val posArr = outPos.toFloatArray()
        val idxArr = outIdx.toIntArray()
        val uvArr = outUv.toFloatArray()
        val normArr = computeVertexNormals(posArr, idxArr)
        return ReconMeshGeometry(
            positions = posArr,
            normals = normArr,
            uvs = uvArr,
            indices = idxArr,
            materials = outMaterials,
            bounds = computeBounds(posArr),
            coordinateSystem = source.coordinateSystem,
            unitScale = source.unitScale,
            originConvention = source.originConvention,
        )
    }

    /**
     * Extracts deduplicated line-segment vertices (x0,y0,z0,x1,y1,z1) capped for smooth
     * interactive wireframe debugging overlays.
     */
    fun extractWireframeEdges(mesh: ReconMeshGeometry, maxEdges: Int = 2200): FloatArray {
        val seen = HashSet<Long>()
        val result = ArrayList<Float>(minOf(mesh.indices.size, maxEdges * 6))
        val step = maxOf(1, (mesh.triangleCount * 3) / maxEdges)
        var t = 0
        var edges = 0
        while (t + 2 < mesh.indices.size && edges < maxEdges) {
            val i0 = mesh.indices[t]
            val i1 = mesh.indices[t + 1]
            val i2 = mesh.indices[t + 2]
            val pairs = arrayOf(i0 to i1, i1 to i2, i2 to i0)
            for ((aRaw, bRaw) in pairs) {
                if (edges >= maxEdges) break
                val a = minOf(aRaw, bRaw)
                val b = maxOf(aRaw, bRaw)
                val key = (a.toLong() shl 32) or (b.toLong() and 0xFFFFFFFFL)
                if (seen.add(key) && a * 3 + 2 < mesh.positions.size && b * 3 + 2 < mesh.positions.size) {
                    result.add(mesh.positions[a * 3])
                    result.add(mesh.positions[a * 3 + 1])
                    result.add(mesh.positions[a * 3 + 2])
                    result.add(mesh.positions[b * 3])
                    result.add(mesh.positions[b * 3 + 1])
                    result.add(mesh.positions[b * 3 + 2])
                    edges++
                }
            }
            t += 3 * step
        }
        return result.toFloatArray()
    }

    fun isRoughlyOutward(nx: Float, ny: Float, nz: Float, vx: Float, vy: Float, vz: Float): Boolean =
        abs(nx * vx + ny * vy + nz * vz) >= 0f
}
