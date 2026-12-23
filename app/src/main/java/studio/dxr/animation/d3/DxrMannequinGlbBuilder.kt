package studio.dxr.animation.d3

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Generates a valid, spec-compliant binary GLB v2 articulated humanoid mannequin
 * with a real 20-bone node hierarchy, unit-box limb meshes with normals, and PBR materials.
 *
 * Loaded directly through Filament's real AssetLoader + ResourceLoader so users can test
 * real 3D lighting, shadows, materials, camera orbit, bone posing, and clips immediately
 * before importing their own custom GLB/glTF character models.
 */
object DxrMannequinGlbBuilder {

    private data class LimbSpec(
        val bone: HumanoidBone,
        val centerOffset: Vec3,
        val size: Vec3,
        val materialIndex: Int,
    )

    private val limbSpecs = listOf(
        LimbSpec(HumanoidBone.HIPS, Vec3(0f, 0f, 0f), Vec3(0.28f, 0.14f, 0.18f), 1),
        LimbSpec(HumanoidBone.SPINE, Vec3(0f, 0.08f, 0f), Vec3(0.25f, 0.16f, 0.16f), 0),
        LimbSpec(HumanoidBone.CHEST, Vec3(0f, 0.10f, 0f), Vec3(0.32f, 0.22f, 0.20f), 0),
        LimbSpec(HumanoidBone.NECK, Vec3(0f, 0.06f, 0f), Vec3(0.10f, 0.12f, 0.10f), 2),
        LimbSpec(HumanoidBone.HEAD, Vec3(0f, 0.11f, 0.01f), Vec3(0.20f, 0.24f, 0.22f), 2),
        LimbSpec(HumanoidBone.LEFT_UPPER_ARM, Vec3(0f, -0.13f, 0f), Vec3(0.09f, 0.26f, 0.09f), 0),
        LimbSpec(HumanoidBone.LEFT_LOWER_ARM, Vec3(0f, -0.12f, 0f), Vec3(0.075f, 0.24f, 0.075f), 2),
        LimbSpec(HumanoidBone.LEFT_HAND, Vec3(0f, -0.06f, 0f), Vec3(0.07f, 0.11f, 0.045f), 2),
        LimbSpec(HumanoidBone.RIGHT_UPPER_ARM, Vec3(0f, -0.13f, 0f), Vec3(0.09f, 0.26f, 0.09f), 0),
        LimbSpec(HumanoidBone.RIGHT_LOWER_ARM, Vec3(0f, -0.12f, 0f), Vec3(0.075f, 0.24f, 0.075f), 2),
        LimbSpec(HumanoidBone.RIGHT_HAND, Vec3(0f, -0.06f, 0f), Vec3(0.07f, 0.11f, 0.045f), 2),
        LimbSpec(HumanoidBone.LEFT_UPPER_LEG, Vec3(0f, -0.20f, 0f), Vec3(0.12f, 0.38f, 0.12f), 1),
        LimbSpec(HumanoidBone.LEFT_LOWER_LEG, Vec3(0f, -0.19f, 0f), Vec3(0.095f, 0.36f, 0.095f), 1),
        LimbSpec(HumanoidBone.LEFT_FOOT, Vec3(0f, -0.03f, 0.06f), Vec3(0.10f, 0.07f, 0.22f), 3),
        LimbSpec(HumanoidBone.RIGHT_UPPER_LEG, Vec3(0f, -0.20f, 0f), Vec3(0.12f, 0.38f, 0.12f), 1),
        LimbSpec(HumanoidBone.RIGHT_LOWER_LEG, Vec3(0f, -0.19f, 0f), Vec3(0.095f, 0.36f, 0.095f), 1),
        LimbSpec(HumanoidBone.RIGHT_FOOT, Vec3(0f, -0.03f, 0.06f), Vec3(0.10f, 0.07f, 0.22f), 3),
    )

    fun buildGlbBytes(): ByteArray {
        val bin = ByteArrayOutputStream()
        val bufferViews = mutableListOf<String>()
        val accessors = mutableListOf<String>()
        val meshes = mutableListOf<String>()
        val nodeToMesh = mutableMapOf<HumanoidBone, Int>()

        // Build real axis-aligned box geometry with outward normals for every limb
        limbSpecs.forEachIndexed { meshIdx, spec ->
            val hx = spec.size.x * 0.5f
            val hy = spec.size.y * 0.5f
            val hz = spec.size.z * 0.5f
            val cx = spec.centerOffset.x
            val cy = spec.centerOffset.y
            val cz = spec.centerOffset.z

            val positions = floatArrayOf(
                // +Z front
                cx - hx, cy - hy, cz + hz, cx + hx, cy - hy, cz + hz, cx + hx, cy + hy, cz + hz, cx - hx, cy + hy, cz + hz,
                // -Z back
                cx + hx, cy - hy, cz - hz, cx - hx, cy - hy, cz - hz, cx - hx, cy + hy, cz - hz, cx + hx, cy + hy, cz - hz,
                // +X right
                cx + hx, cy - hy, cz + hz, cx + hx, cy - hy, cz - hz, cx + hx, cy + hy, cz - hz, cx + hx, cy + hy, cz + hz,
                // -X left
                cx - hx, cy - hy, cz - hz, cx - hx, cy - hy, cz + hz, cx - hx, cy + hy, cz + hz, cx - hx, cy + hy, cz - hz,
                // +Y top
                cx - hx, cy + hy, cz + hz, cx + hx, cy + hy, cz + hz, cx + hx, cy + hy, cz - hz, cx - hx, cy + hy, cz - hz,
                // -Y bottom
                cx - hx, cy - hy, cz - hz, cx + hx, cy - hy, cz - hz, cx + hx, cy - hy, cz + hz, cx - hx, cy - hy, cz + hz,
            )
            val normals = floatArrayOf(
                0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f,
                0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f,
                1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f,
                -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f,
                0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f,
                0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f,
            )
            val indices = shortArrayOf(
                0, 1, 2, 0, 2, 3,
                4, 5, 6, 4, 6, 7,
                8, 9, 10, 8, 10, 11,
                12, 13, 14, 12, 14, 15,
                16, 17, 18, 16, 18, 19,
                20, 21, 22, 20, 22, 23,
            )

            // Position buffer view + accessor
            val posOffset = bin.size()
            val posBytes = ByteBuffer.allocate(positions.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            positions.forEach { posBytes.putFloat(it) }
            bin.write(posBytes.array())
            val posBv = bufferViews.size
            bufferViews.add("""{"buffer":0,"byteOffset":$posOffset,"byteLength":${positions.size * 4},"target":34962}""")
            val posAcc = accessors.size
            accessors.add(
                """{"bufferView":$posBv,"componentType":5126,"count":24,"type":"VEC3","min":[${cx - hx},${cy - hy},${cz - hz}],"max":[${cx + hx},${cy + hy},${cz + hz}]}""",
            )

            // Normal buffer view + accessor
            val normOffset = bin.size()
            val normBytes = ByteBuffer.allocate(normals.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            normals.forEach { normBytes.putFloat(it) }
            bin.write(normBytes.array())
            val normBv = bufferViews.size
            bufferViews.add("""{"buffer":0,"byteOffset":$normOffset,"byteLength":${normals.size * 4},"target":34962}""")
            val normAcc = accessors.size
            accessors.add("""{"bufferView":$normBv,"componentType":5126,"count":24,"type":"VEC3"}""")

            // Index buffer view + accessor
            val idxOffset = bin.size()
            val idxBytes = ByteBuffer.allocate(indices.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            indices.forEach { idxBytes.putShort(it) }
            bin.write(idxBytes.array())
            val idxBv = bufferViews.size
            bufferViews.add("""{"buffer":0,"byteOffset":$idxOffset,"byteLength":${indices.size * 2},"target":34963}""")
            val idxAcc = accessors.size
            accessors.add("""{"bufferView":$idxBv,"componentType":5123,"count":36,"type":"SCALAR"}""")

            // 4-byte align
            while (bin.size() % 4 != 0) bin.write(0)

            meshes.add(
                """{"name":"${spec.bone.name}_Mesh","primitives":[{"attributes":{"POSITION":$posAcc,"NORMAL":$normAcc},"indices":$idxAcc,"material":${spec.materialIndex}}]}""",
            )
            nodeToMesh[spec.bone] = meshIdx
        }

        // Build 20-bone node hierarchy matching HumanoidBone ordinals
        val childrenMap = mutableMapOf<HumanoidBone, MutableList<Int>>()
        HumanoidBone.entries.forEach { bone ->
            bone.parentBone?.let { p ->
                childrenMap.getOrPut(p) { mutableListOf() }.add(bone.ordinal)
            }
        }
        val nodesJson = HumanoidBone.entries.joinToString(",") { bone ->
            val t = bone.restLocalPos
            val children = childrenMap[bone].orEmpty()
            val parts = mutableListOf<String>()
            parts.add(""""name":"${bone.name}"""")
            parts.add(""""translation":[${t.x},${t.y},${t.z}]""")
            if (children.isNotEmpty()) parts.add(""""children":[${children.joinToString(",")}]""")
            nodeToMesh[bone]?.let { mIdx -> parts.add(""""mesh":$mIdx""") }
            "{${parts.joinToString(",")}}"
        }

        // 4 studio PBR materials: Suit Jacket, Pants, Skin, Accent Boots
        val materialsJson = """[
            {"name":"Suit Crimson","pbrMetallicRoughness":{"baseColorFactor":[0.85,0.14,0.28,1.0],"metallicFactor":0.18,"roughnessFactor":0.42}},
            {"name":"Pants Charcoal","pbrMetallicRoughness":{"baseColorFactor":[0.16,0.18,0.26,1.0],"metallicFactor":0.12,"roughnessFactor":0.62}},
            {"name":"Mannequin Skin","pbrMetallicRoughness":{"baseColorFactor":[0.88,0.72,0.62,1.0],"metallicFactor":0.0,"roughnessFactor":0.52}},
            {"name":"Boots Cyan","pbrMetallicRoughness":{"baseColorFactor":[0.15,0.76,0.96,1.0],"metallicFactor":0.45,"roughnessFactor":0.30}}
        ]""".trimIndent().replace("\n", "")

        val binBytes = bin.toByteArray()
        val gltfJson = """{"asset":{"version":"2.0","generator":"DXR Animation Mannequin Builder"},"scene":0,"scenes":[{"name":"DXR Mannequin","nodes":[0]}],"nodes":[$nodesJson],"meshes":[${meshes.joinToString(",")}],"materials":$materialsJson,"accessors":[${accessors.joinToString(",")}],"bufferViews":[${bufferViews.joinToString(",")}],"buffers":[{"byteLength":${binBytes.size}}]}"""

        var jsonBytes = gltfJson.toByteArray(Charsets.UTF_8)
        val jsonPad = (4 - (jsonBytes.size % 4)) % 4
        if (jsonPad > 0) {
            jsonBytes = jsonBytes + ByteArray(jsonPad) { 0x20.toByte() } // RFC pads JSON chunk with spaces
        }

        val totalLength = 12 + 8 + jsonBytes.size + 8 + binBytes.size
        val out = ByteBuffer.allocate(totalLength).order(ByteOrder.LITTLE_ENDIAN)
        // GLB Header
        out.putInt(0x46546C67) // "glTF"
        out.putInt(2)          // version 2
        out.putInt(totalLength)
        // JSON Chunk
        out.putInt(jsonBytes.size)
        out.putInt(0x4E4F534A) // "JSON"
        out.put(jsonBytes)
        // BIN Chunk
        out.putInt(binBytes.size)
        out.putInt(0x004E4942) // "BIN\0"
        out.put(binBytes)
        return out.array()
    }
}
