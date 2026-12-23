package studio.dxr.animation.d3

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Result of parsing and validating a GLB (v2 binary) or glTF (v2 JSON) file.
 * Runs cleanly on both JVM unit tests and Android runtime with zero Android framework dependency.
 */
data class ParsedGlbModel(
    val format: Model3DFormat,
    val generator: String?,
    val version: String,
    val nodes: List<Dxr3DNodeInfo>,
    val meshCount: Int,
    val vertexCount: Int,
    val materialOverrides: List<Dxr3DMaterialOverride>,
    val textureCount: Int,
    val embeddedTextureCount: Int,
    val externalTextureUris: List<String>,
    val boneNames: List<String>,
    val hasSkinning: Boolean,
    val hasInverseBindMatrices: Boolean,
    val morphTargetNames: List<String>,
    val animationClipNames: List<String>,
    val warnings: List<String>,
    val boneMappingReport: BoneMappingReport,
    val totalSizeBytes: Long,
)

object GlbGltfParser {
    private const val GLB_MAGIC = 0x46546C67 // "glTF" in little-endian
    private const val GLB_CHUNK_JSON = 0x4E4F534A // "JSON"
    private const val GLB_CHUNK_BIN = 0x004E4942 // "BIN\u0000"

    private val moshi: Moshi by lazy { Moshi.Builder().build() }
    private val mapAdapter by lazy {
        val type = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        moshi.adapter<Map<String, Any?>>(type)
    }

    fun detectFormat(fileName: String, bytes: ByteArray): Model3DFormat? {
        if (bytes.size >= 4) {
            val magic = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (magic == GLB_MAGIC) return Model3DFormat.GLB
        }
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".glb") -> Model3DFormat.GLB
            lower.endsWith(".gltf") -> Model3DFormat.GLTF
            bytes.isNotEmpty() && bytes.first().toInt().toChar() == '{' -> Model3DFormat.GLTF
            else -> null
        }
    }

    fun parse(fileName: String, bytes: ByteArray): Result<ParsedGlbModel> = runCatching {
        if (bytes.isEmpty()) error("Selected 3D model file is empty.")
        val format = detectFormat(fileName, bytes)
            ?: error("Unsupported 3D file format for \"$fileName\". Select a valid .glb or .gltf (glTF 2.0) model.")

        val jsonText = when (format) {
            Model3DFormat.GLB -> extractGlbJsonChunk(bytes)
            Model3DFormat.GLTF -> bytes.toString(Charsets.UTF_8)
        }

        val root = runCatching { mapAdapter.fromJson(jsonText) }.getOrNull()
            ?: error("Malformed glTF JSON payload inside \"$fileName\".")

        val asset = root["asset"].asMap()
            ?: error("Missing required \"asset\" object in glTF 2.0 file.")
        val version = asset["version"] as? String ?: ""
        if (!version.startsWith("2")) {
            error("Unsupported glTF version \"$version\". Only glTF 2.0 models are supported.")
        }
        val generator = asset["generator"] as? String
        val warnings = mutableListOf<String>()

        // Buffers & external references
        val buffers = root["buffers"].asListOfMaps()
        buffers.forEachIndexed { idx, buf ->
            val uri = buf["uri"] as? String
            if (uri != null && !uri.startsWith("data:")) {
                warnings.add("Buffer #$idx references external file \"$uri\". Bundle textures/buffers inside a .glb for full portability.")
            }
        }

        // Images / textures
        val images = root["images"].asListOfMaps()
        val textures = root["textures"].asListOfMaps()
        var embeddedImages = 0
        val externalUris = mutableListOf<String>()
        images.forEach { img ->
            val uri = img["uri"] as? String
            val bufferView = img["bufferView"]
            when {
                bufferView != null -> embeddedImages++
                uri != null && uri.startsWith("data:") -> embeddedImages++
                uri != null -> externalUris.add(uri)
            }
        }
        if (externalUris.isNotEmpty()) {
            warnings.add("${externalUris.size} external texture reference(s) detected: ${externalUris.take(3).joinToString()}. Embedded GLB textures are strongly recommended.")
        }

        // Accessors (used for vertex counts)
        val accessors = root["accessors"].asListOfMaps()

        // Meshes & morph targets
        val meshes = root["meshes"].asListOfMaps()
        var totalVertices = 0
        val morphTargetNames = mutableListOf<String>()
        meshes.forEach { mesh ->
            val prims = mesh["primitives"].asListOfMaps()
            prims.forEach { prim ->
                val attrs = prim["attributes"].asMap()
                val posIdx = attrs?.get("POSITION").asInt()
                if (posIdx != null && posIdx in accessors.indices) {
                    totalVertices += accessors[posIdx]["count"].asInt() ?: 0
                }
                val targets = prim["targets"].asListOfMaps()
                if (targets.isNotEmpty() && morphTargetNames.isEmpty()) {
                    val targetNames = mesh["extras"].asMap()?.get("targetNames") as? List<*>
                    if (targetNames != null && targetNames.isNotEmpty()) {
                        targetNames.forEach { t -> if (t is String) morphTargetNames.add(t) }
                    } else {
                        for (i in targets.indices) morphTargetNames.add("morph_$i")
                    }
                }
            }
        }

        // Materials
        val materialsRaw = root["materials"].asListOfMaps()
        val materialOverrides = materialsRaw.mapIndexed { idx, mat ->
            val matName = (mat["name"] as? String)?.takeIf { it.isNotBlank() } ?: "Material $idx"
            val pbr = mat["pbrMetallicRoughness"].asMap()
            val baseColor = pbr?.get("baseColorFactor").asFloatList()
            val baseHex = if (baseColor.size >= 3) {
                rgbaToHex(baseColor[0], baseColor[1], baseColor[2], baseColor.getOrElse(3) { 1f })
            } else 0xFFE6E6F0L
            val metallic = (pbr?.get("metallicFactor").asFloat() ?: 1f).coerceIn(0f, 1f)
            val roughness = (pbr?.get("roughnessFactor").asFloat() ?: 1f).coerceIn(0f, 1f)
            val opacity = if (baseColor.size >= 4) baseColor[3].coerceIn(0f, 1f) else 1f
            val emissive = mat["emissiveFactor"].asFloatList()
            val emissiveHex = if (emissive.size >= 3) {
                rgbaToHex(emissive[0], emissive[1], emissive[2], 1f)
            } else 0xFF000000L
            val emissiveStrength = if (emissive.size >= 3) maxOf(emissive[0], emissive[1], emissive[2]).coerceIn(0f, 4f) else 0f
            Dxr3DMaterialOverride(
                materialName = matName,
                materialIndex = idx,
                baseColorHex = baseHex,
                metallic = metallic,
                roughness = roughness,
                opacity = opacity,
                emissiveColorHex = emissiveHex,
                emissiveStrength = emissiveStrength,
            )
        }

        // Nodes & parent hierarchy
        val rawNodes = root["nodes"].asListOfMaps()
        val parentMap = mutableMapOf<Int, Int>()
        rawNodes.forEachIndexed { idx, node ->
            val children = (node["children"] as? List<*>)?.mapNotNull { it.asInt() }.orEmpty()
            children.forEach { childIdx -> parentMap[childIdx] = idx }
        }
        val nodeNames = rawNodes.mapIndexed { idx, n -> (n["name"] as? String)?.takeIf { it.isNotBlank() } ?: "Node $idx" }
        val mappingReport = DxrHumanoidRig.autoMapNodeNames(nodeNames)

        val nodes = rawNodes.mapIndexed { idx, node ->
            val name = nodeNames[idx]
            val tList = node["translation"].asFloatList()
            val rList = node["rotation"].asFloatList()
            val sList = node["scale"].asFloatList()
            val translation = if (tList.size >= 3) Vec3(tList[0], tList[1], tList[2]) else Vec3.ZERO
            val rotationDeg = if (rList.size >= 4) Quat(rList[0], rList[1], rList[2], rList[3]).toEulerDeg() else Vec3.ZERO
            val scale = if (sList.size >= 3) Vec3(sList[0], sList[1], sList[2]) else Vec3.ONE
            Dxr3DNodeInfo(
                index = idx,
                name = name,
                parentIndex = parentMap[idx],
                translation = translation,
                rotationDeg = rotationDeg,
                scale = scale,
                meshIndex = node["mesh"].asInt(),
                skinIndex = node["skin"].asInt(),
                mappedBone = DxrHumanoidRig.matchHumanoidBone(name),
            )
        }

        // Skins / Skeletons
        val skins = root["skins"].asListOfMaps()
        val hasSkinning = skins.isNotEmpty()
        var hasIbm = false
        val boneNames = mutableListOf<String>()
        skins.forEach { skin ->
            if (skin["inverseBindMatrices"] != null) hasIbm = true
            val joints = (skin["joints"] as? List<*>)?.mapNotNull { it.asInt() }.orEmpty()
            joints.forEach { jIdx ->
                val bName = nodeNames.getOrNull(jIdx) ?: "Joint $jIdx"
                if (bName !in boneNames) boneNames.add(bName)
            }
        }
        if (hasSkinning && !hasIbm) {
            warnings.add("Skin found without explicit inverseBindMatrices accessor; Filament will compute identity bind transforms.")
        }

        // Animation clips
        val anims = root["animations"].asListOfMaps()
        val clipNames = anims.mapIndexed { idx, anim ->
            (anim["name"] as? String)?.takeIf { it.isNotBlank() } ?: "Clip ${idx + 1}"
        }

        // Extensions check (be honest about unsupported extensions)
        val requiredExt = (root["extensionsRequired"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        val supportedExtensions = setOf(
            "KHR_materials_pbrSpecularGlossiness",
            "KHR_materials_unlit",
            "KHR_materials_emissive_strength",
            "KHR_materials_ior",
            "KHR_materials_transmission",
            "KHR_materials_clearcoat",
            "KHR_materials_sheen",
            "KHR_texture_transform",
            "KHR_lights_punctual",
        )
        val unsupported = requiredExt.filterNot { it in supportedExtensions }
        if (unsupported.isNotEmpty()) {
            warnings.add("Required glTF extension(s) may not be fully supported: ${unsupported.joinToString()}.")
        }

        ParsedGlbModel(
            format = format,
            generator = generator,
            version = version,
            nodes = nodes,
            meshCount = meshes.size,
            vertexCount = totalVertices,
            materialOverrides = materialOverrides,
            textureCount = textures.size.coerceAtLeast(images.size),
            embeddedTextureCount = embeddedImages,
            externalTextureUris = externalUris,
            boneNames = boneNames,
            hasSkinning = hasSkinning,
            hasInverseBindMatrices = hasIbm,
            morphTargetNames = morphTargetNames,
            animationClipNames = clipNames,
            warnings = warnings,
            boneMappingReport = mappingReport,
            totalSizeBytes = bytes.size.toLong(),
        )
    }

    private fun extractGlbJsonChunk(bytes: ByteArray): String {
        if (bytes.size < 20) error("Truncated GLB file: header requires at least 20 bytes.")
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buf.int
        if (magic != GLB_MAGIC) error("Invalid GLB magic header. File is not a valid binary glTF (.glb).")
        val version = buf.int
        if (version != 2) error("Unsupported GLB version $version. Only GLB v2 is supported.")
        val declaredLength = buf.int
        if (declaredLength <= 0 || declaredLength > bytes.size) {
            error("Corrupted GLB header: declared length ($declaredLength) exceeds file size (${bytes.size}).")
        }
        val chunkLength = buf.int
        val chunkType = buf.int
        if (chunkType != GLB_CHUNK_JSON) {
            error("Malformed GLB: first chunk is not JSON.")
        }
        if (chunkLength <= 0 || 20 + chunkLength > bytes.size) {
            error("Truncated GLB JSON chunk ($chunkLength bytes).")
        }
        // Validate optional second BIN chunk header if present
        val nextOffset = 20 + chunkLength
        if (nextOffset + 8 <= declaredLength && nextOffset + 8 <= bytes.size) {
            buf.position(nextOffset)
            val binLen = buf.int
            val binType = buf.int
            if (binType == GLB_CHUNK_BIN && (binLen < 0 || nextOffset + 8 + binLen > bytes.size)) {
                error("Truncated GLB BIN chunk ($binLen bytes).")
            }
        }
        return String(bytes, 20, chunkLength, Charsets.UTF_8).trimEnd('\u0000', ' ')
    }

    private fun rgbaToHex(r: Float, g: Float, b: Float, a: Float): Long {
        val ai = (a.coerceIn(0f, 1f) * 255f).roundToInt().toLong()
        val ri = (r.coerceIn(0f, 1f) * 255f).roundToInt().toLong()
        val gi = (g.coerceIn(0f, 1f) * 255f).roundToInt().toLong()
        val bi = (b.coerceIn(0f, 1f) * 255f).roundToInt().toLong()
        return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    @Suppress("UNCHECKED_CAST")
    private fun Any?.asMap(): Map<String, Any?>? = this as? Map<String, Any?>

    @Suppress("UNCHECKED_CAST")
    private fun Any?.asListOfMaps(): List<Map<String, Any?>> =
        (this as? List<*>)?.mapNotNull { it as? Map<String, Any?> }.orEmpty()

    private fun Any?.asInt(): Int? = when (this) {
        is Number -> toInt()
        else -> null
    }

    private fun Any?.asFloat(): Float? = when (this) {
        is Number -> toFloat()
        else -> null
    }

    private fun Any?.asFloatList(): List<Float> =
        (this as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() }.orEmpty()
}
