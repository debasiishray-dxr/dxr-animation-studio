package studio.dxr.animation.recon3d

import studio.dxr.animation.d3.GlbGltfParser
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Spec-compliant binary GLB v2 builder for reconstructed 3D characters.
 * Writes real POSITION, NORMAL, TEXCOORD_0, indices, PBR metallicRoughness materials,
 * and an embedded PNG texture atlas (baseColorTexture + sampler + bufferView).
 *
 * Coordinate convention: RIGHT_HANDED_Y_UP, meters, origin at bottom-center (0, 0, 0).
 */
object ReconstructionGlbBuilder {

    const val GLB_MAGIC = 0x46546C67 // "glTF"
    const val GLB_VERSION = 2
    const val CHUNK_JSON = 0x4E4F534A // "JSON"
    const val CHUNK_BIN = 0x004E4942  // "BIN\0"

    fun buildGlbBytes(
        name: String,
        mesh: ReconMeshGeometry,
        atlasPngBytes: ByteArray?,
        provenance: ReconProvenance,
    ): ByteArray {
        require(mesh.vertexCount > 0 && mesh.indices.isNotEmpty()) {
            "Cannot serialize empty geometry to GLB."
        }
        val bin = ByteArrayOutputStream()
        val bufferViews = mutableListOf<String>()
        val accessors = mutableListOf<String>()

        fun pad4() {
            while (bin.size() % 4 != 0) bin.write(0)
        }

        // 1. POSITION (VEC3 float)
        val posOffset = bin.size()
        val posBuf = ByteBuffer.allocate(mesh.positions.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        mesh.positions.forEach { posBuf.putFloat(if (it.isFinite()) it else 0f) }
        bin.write(posBuf.array())
        val posBv = bufferViews.size
        bufferViews.add("""{"buffer":0,"byteOffset":$posOffset,"byteLength":${mesh.positions.size * 4},"target":34962}""")
        val posAcc = accessors.size
        val b = mesh.bounds
        accessors.add(
            String.format(
                Locale.US,
                """{"bufferView":%d,"componentType":5126,"count":%d,"type":"VEC3","min":[%.5f,%.5f,%.5f],"max":[%.5f,%.5f,%.5f]}""",
                posBv, mesh.vertexCount, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ,
            ),
        )
        pad4()

        // 2. NORMAL (VEC3 float)
        val normOffset = bin.size()
        val normBuf = ByteBuffer.allocate(mesh.normals.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        mesh.normals.forEach { normBuf.putFloat(if (it.isFinite()) it else 0f) }
        bin.write(normBuf.array())
        val normBv = bufferViews.size
        bufferViews.add("""{"buffer":0,"byteOffset":$normOffset,"byteLength":${mesh.normals.size * 4},"target":34962}""")
        val normAcc = accessors.size
        accessors.add("""{"bufferView":$normBv,"componentType":5126,"count":${mesh.vertexCount},"type":"VEC3"}""")
        pad4()

        // 3. TEXCOORD_0 (VEC2 float)
        val uvOffset = bin.size()
        val uvBuf = ByteBuffer.allocate(mesh.uvs.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        mesh.uvs.forEach { uvBuf.putFloat(if (it.isFinite()) it.coerceIn(0f, 1f) else 0f) }
        bin.write(uvBuf.array())
        val uvBv = bufferViews.size
        bufferViews.add("""{"buffer":0,"byteOffset":$uvOffset,"byteLength":${mesh.uvs.size * 4},"target":34962}""")
        val uvAcc = accessors.size
        accessors.add("""{"bufferView":$uvBv,"componentType":5126,"count":${mesh.vertexCount},"type":"VEC2"}""")
        pad4()

        // 4. Per-material index slices & primitives
        val useUint = mesh.vertexCount > 65_535
        val componentType = if (useUint) 5125 else 5123 // UNSIGNED_INT / UNSIGNED_SHORT
        val primitives = mutableListOf<String>()
        val materialsJson = mutableListOf<String>()

        val hasAtlas = atlasPngBytes != null && atlasPngBytes.isNotEmpty()
        var imageBv = -1
        if (hasAtlas) {
            pad4()
            imageBv = bufferViews.size
            val imgOffset = bin.size()
            bin.write(atlasPngBytes!!)
            bufferViews.add("""{"buffer":0,"byteOffset":$imgOffset,"byteLength":${atlasPngBytes.size}}""")
            pad4()
        }

        val activeMats = mesh.materials.filter { it.indexCount >= 3 }
        activeMats.forEachIndexed { matIdx, mat ->
            pad4()
            val idxOffset = bin.size()
            val sliceStart = mat.startIndex.coerceIn(0, mesh.indices.size)
            val sliceEnd = (mat.startIndex + mat.indexCount).coerceIn(sliceStart, mesh.indices.size)
            val count = sliceEnd - sliceStart
            val idxBytes = if (useUint) {
                ByteBuffer.allocate(count * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
                    for (i in sliceStart until sliceEnd) putInt(mesh.indices[i].coerceIn(0, mesh.vertexCount - 1))
                }.array()
            } else {
                ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
                    for (i in sliceStart until sliceEnd) putShort(mesh.indices[i].coerceIn(0, mesh.vertexCount - 1).toShort())
                }.array()
            }
            bin.write(idxBytes)
            val idxBv = bufferViews.size
            bufferViews.add("""{"buffer":0,"byteOffset":$idxOffset,"byteLength":${idxBytes.size},"target":34963}""")
            val idxAcc = accessors.size
            accessors.add("""{"bufferView":$idxBv,"componentType":$componentType,"count":$count,"type":"SCALAR"}""")
            pad4()

            val r = ((mat.baseColorHex shr 16) and 0xFF) / 255.0
            val g = ((mat.baseColorHex shr 8) and 0xFF) / 255.0
            val bl = (mat.baseColorHex and 0xFF) / 255.0
            val safeName = mat.name.replace("\"", "'")
            val texPart = if (hasAtlas && mat.usesTextureAtlas) {
                ""","baseColorTexture":{"index":0},"baseColorFactor":[1.0,1.0,1.0,1.0]"""
            } else {
                String.format(Locale.US, ""","baseColorFactor":[%.3f,%.3f,%.3f,1.0]""", r, g, bl)
            }
            val emissivePart = if (mat.emissiveStrength > 0.01f) {
                String.format(
                    Locale.US,
                    ""","emissiveFactor":[%.3f,%.3f,%.3f]""",
                    (r * mat.emissiveStrength).coerceIn(0.0, 1.0),
                    (g * mat.emissiveStrength).coerceIn(0.0, 1.0),
                    (bl * mat.emissiveStrength).coerceIn(0.0, 1.0),
                )
            } else ""
            val doubleSidedPart = if (mat.doubleSided) ""","doubleSided":true""" else ""
            materialsJson.add(
                String.format(
                    Locale.US,
                    """{"name":"%s","pbrMetallicRoughness":{"metallicFactor":%.3f,"roughnessFactor":%.3f%s}%s%s}""",
                    safeName,
                    mat.metallic.coerceIn(0f, 1f),
                    mat.roughness.coerceIn(0f, 1f),
                    texPart,
                    emissivePart,
                    doubleSidedPart,
                ),
            )
            primitives.add(
                """{"attributes":{"POSITION":$posAcc,"NORMAL":$normAcc,"TEXCOORD_0":$uvAcc},"indices":$idxAcc,"material":$matIdx,"mode":4}""",
            )
        }

        val imagesSection = if (hasAtlas) {
            ""","samplers":[{"magFilter":9729,"minFilter":9987,"wrapS":33071,"wrapT":33071}],"images":[{"bufferView":$imageBv,"mimeType":"image/png","name":"character_atlas"}],"textures":[{"sampler":0,"source":0}]"""
        } else ""

        val safeCharName = name.replace("\"", "'").ifBlank { "DXR Reconstructed Character" }
        val binBytes = bin.toByteArray()
        val gltfJson = """{"asset":{"version":"2.0","generator":"DXR Animation Phase 8.2 Reconstructor","extras":{"coordinateSystem":"${mesh.coordinateSystem}","unitScale":"${mesh.unitScale}","origin":"${mesh.originConvention}","provider":"${provenance.providerType.name}","modelId":"${provenance.modelId}","isNeuralAi":${provenance.isNeuralAiReconstruction}}},"scene":0,"scenes":[{"name":"$safeCharName","nodes":[0]}],"nodes":[{"name":"$safeCharName","mesh":0}],"meshes":[{"name":"${safeCharName}_Mesh","primitives":[${primitives.joinToString(",")}]}],"materials":[${materialsJson.joinToString(",")}]$imagesSection,"accessors":[${accessors.joinToString(",")}],"bufferViews":[${bufferViews.joinToString(",")}],"buffers":[{"byteLength":${binBytes.size}}]}"""

        var jsonBytes = gltfJson.toByteArray(Charsets.UTF_8)
        val jsonPad = (4 - (jsonBytes.size % 4)) % 4
        if (jsonPad > 0) {
            jsonBytes = jsonBytes + ByteArray(jsonPad) { 0x20.toByte() }
        }

        val totalLength = 12 + 8 + jsonBytes.size + 8 + binBytes.size
        val out = ByteBuffer.allocate(totalLength).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(GLB_MAGIC)
        out.putInt(GLB_VERSION)
        out.putInt(totalLength)
        out.putInt(jsonBytes.size)
        out.putInt(CHUNK_JSON)
        out.put(jsonBytes)
        out.putInt(binBytes.size)
        out.putInt(CHUNK_BIN)
        out.put(binBytes)
        return out.array()
    }
}

/**
 * Validates binary GLB v2 conformance before saving, rendering, or claiming a file is a valid GLB.
 */
object GlbStructureValidator {

    fun validate(fileName: String, bytes: ByteArray): GlbValidationReport {
        val issues = mutableListOf<String>()
        if (bytes.size < 20) {
            return GlbValidationReport(
                isValid = false,
                byteLength = bytes.size.toLong(),
                glbVersion = 0,
                hasPositionAccessor = false,
                hasNormalAccessor = false,
                hasUvAccessor = false,
                hasIndicesAccessor = false,
                hasMaterials = false,
                hasEmbeddedTexture = false,
                vertexCount = 0,
                meshCount = 0,
                issues = listOf("GLB file is too short (${bytes.size} bytes)."),
            )
        }
        val header = ByteBuffer.wrap(bytes, 0, 12).order(ByteOrder.LITTLE_ENDIAN)
        val magic = header.int
        val version = header.int
        val declaredLen = header.int
        if (magic != ReconstructionGlbBuilder.GLB_MAGIC) {
            issues.add("Invalid GLB magic header (expected 0x46546C67 'glTF').")
        }
        if (version != 2) {
            issues.add("Unsupported GLB version ($version); expected version 2.")
        }
        if (declaredLen != bytes.size) {
            issues.add("Declared GLB length ($declaredLen) does not match actual size (${bytes.size}).")
        }

        // Parse JSON chunk via existing DXR GlbGltfParser
        val parsedRes = GlbGltfParser.parse(fileName, bytes)
        if (parsedRes.isFailure) {
            issues.add(parsedRes.exceptionOrNull()?.message ?: "Failed to parse GLB JSON chunk.")
            return GlbValidationReport(
                isValid = false,
                byteLength = bytes.size.toLong(),
                glbVersion = version,
                hasPositionAccessor = false,
                hasNormalAccessor = false,
                hasUvAccessor = false,
                hasIndicesAccessor = false,
                hasMaterials = false,
                hasEmbeddedTexture = false,
                vertexCount = 0,
                meshCount = 0,
                issues = issues,
            )
        }

        val parsed = parsedRes.getOrThrow()
        val jsonChunkLen = ByteBuffer.wrap(bytes, 12, 4).order(ByteOrder.LITTLE_ENDIAN).int
        val jsonChunkType = ByteBuffer.wrap(bytes, 16, 4).order(ByteOrder.LITTLE_ENDIAN).int
        if (jsonChunkType != ReconstructionGlbBuilder.CHUNK_JSON) {
            issues.add("First GLB chunk is not JSON.")
        }
        val jsonText = if (20 + jsonChunkLen <= bytes.size && jsonChunkLen > 0) {
            String(bytes, 20, jsonChunkLen, Charsets.UTF_8)
        } else ""

        val hasPos = jsonText.contains("\"POSITION\"")
        val hasNorm = jsonText.contains("\"NORMAL\"")
        val hasUv = jsonText.contains("\"TEXCOORD_0\"")
        val hasIdx = jsonText.contains("\"indices\"")
        val hasMats = parsed.materialOverrides.isNotEmpty()
        val hasTex = parsed.embeddedTextureCount > 0

        if (!hasPos) issues.add("Missing POSITION attribute accessor.")
        if (!hasNorm) issues.add("Missing NORMAL attribute accessor.")
        if (!hasIdx) issues.add("Missing triangle indices accessor.")
        if (parsed.vertexCount <= 0) issues.add("GLB contains 0 vertices.")
        if (parsed.meshCount <= 0) issues.add("GLB contains 0 meshes.")

        // Ensure BIN chunk header exists and fits
        val binHeaderStart = 20 + jsonChunkLen
        if (binHeaderStart + 8 <= bytes.size) {
            val binLen = ByteBuffer.wrap(bytes, binHeaderStart, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val binType = ByteBuffer.wrap(bytes, binHeaderStart + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (binType != ReconstructionGlbBuilder.CHUNK_BIN) {
                issues.add("Second GLB chunk is not BIN.")
            }
            if (binHeaderStart + 8 + binLen > bytes.size) {
                issues.add("BIN chunk extends past end of GLB file.")
            }
        } else {
            issues.add("Missing binary buffer chunk (BIN).")
        }

        return GlbValidationReport(
            isValid = issues.isEmpty(),
            byteLength = bytes.size.toLong(),
            glbVersion = version,
            hasPositionAccessor = hasPos,
            hasNormalAccessor = hasNorm,
            hasUvAccessor = hasUv,
            hasIndicesAccessor = hasIdx,
            hasMaterials = hasMats,
            hasEmbeddedTexture = hasTex,
            vertexCount = parsed.vertexCount,
            meshCount = parsed.meshCount,
            issues = issues,
        )
    }
}
