package studio.dxr.animation.character

enum class CharacterStyle(val label: String, val note: String) {
    INDIAN("Indian", "Contemporary & traditional silhouettes"),
    AMERICAN("American", "Modern editorial & casual styling"),
    KOREAN("Korean", "Sharp urban & K-pop inspired aesthetics"),
    GEN_Z("Modern Gen-Z", "Streetwear, layered fits & bold palettes"),
    ANIME("Anime-Inspired", "Expressive cel-shaded proportions"),
    SEMI_REALISTIC("Semi-Realistic", "Grounded anatomy with stylized polish"),
    STYLIZED_3D("Stylized 3D", "Rounded forms tailored for future GLB rigs"),
}

enum class BodyType(val label: String) {
    SLIM("Slim"),
    ATHLETIC("Athletic"),
    AVERAGE("Average"),
    BROAD("Broad"),
    COMPACT("Compact"),
}

enum class FacialStructure(val label: String) {
    OVAL("Oval"),
    ANGULAR("Angular"),
    ROUND("Round"),
    HEART("Heart"),
    SQUARE("Square"),
}

enum class HairStyle(val label: String) {
    SHORT_TEXTURED("Short Textured"),
    SIDE_PART("Side Part"),
    WAVY_MID("Wavy Mid-Length"),
    LONG_FLOW("Long Flow"),
    HIGH_PONYTAIL("High Ponytail"),
    CURLY_CROP("Curly Crop"),
    SPIKED_ANIME("Layered Anime"),
}

enum class OutfitStyle(val label: String) {
    STREETWEAR("Streetwear Jacket"),
    CASUAL_HOODIE("Minimal Hoodie"),
    FORMAL_SUIT("Studio Blazer"),
    TECHWEAR("Cyber Techwear"),
    TRADITIONAL_MODERN("Modern Ethnic"),
    STAGE_FIT("Music Video Stage Fit"),
}

enum class CharacterRigPart(val label: String, val group: String) {
    HEAD("Head", "Upper Body"),
    NECK("Neck", "Upper Body"),
    BODY("Body", "Core"),
    LEFT_ARM("Left Arm", "Arms"),
    RIGHT_ARM("Right Arm", "Arms"),
    LEFT_HAND("Left Hand", "Arms"),
    RIGHT_HAND("Right Hand", "Arms"),
    LEFT_LEG("Left Leg", "Legs"),
    RIGHT_LEG("Right Leg", "Legs"),
    EYES("Eyes", "Face"),
    EYEBROWS("Eyebrows", "Face"),
    MOUTH("Mouth", "Face"),
    FACIAL_EXPRESSIONS("Expressions", "Face"),
}

enum class FacialExpression(val label: String) {
    NEUTRAL("Neutral"),
    SMILE("Smile"),
    DETERMINED("Determined"),
    SURPRISED("Surprised"),
    SERIOUS("Serious"),
    SINGING("Singing"),
}

data class ReadymadeCharacterTemplate(
    val id: String,
    val name: String,
    val style: CharacterStyle,
    val bodyType: BodyType,
    val facialStructure: FacialStructure,
    val hairStyle: HairStyle,
    val outfitStyle: OutfitStyle,
    val primaryHex: Long,
    val accentHex: Long,
)

data class CustomCharacterSpec(
    val name: String = "New Character",
    val style: CharacterStyle = CharacterStyle.GEN_Z,
    val bodyType: BodyType = BodyType.ATHLETIC,
    val facialStructure: FacialStructure = FacialStructure.OVAL,
    val hairStyle: HairStyle = HairStyle.SHORT_TEXTURED,
    val outfitStyle: OutfitStyle = OutfitStyle.STREETWEAR,
    val expression: FacialExpression = FacialExpression.NEUTRAL,
    val skinToneHex: Long = 0xFFD9B08C,
    val hairColorHex: Long = 0xFF1E1E28,
    val outfitColorHex: Long = 0xFFFF1E3C,
    val accentColorHex: Long = 0xFF00E5FF,
)

data class RigBoneTransform(
    val part: CharacterRigPart,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val rotationDeg: Float = 0f,
    val scale: Float = 1f,
)

interface CharacterRiggingEngine {
    fun listControllableParts(): List<CharacterRigPart>
    fun applyTransform(part: CharacterRigPart, transform: RigBoneTransform)
    fun resetRig()
}

interface AiCharacterGenerator {
    val isAvailableInCurrentBuild: Boolean
    suspend fun generateCharacterDraft(prompt: String, style: CharacterStyle): Result<CustomCharacterSpec>
}

val BuiltInCharacterTemplates: List<ReadymadeCharacterTemplate> = listOf(
    ReadymadeCharacterTemplate("tpl_aarav", "Aarav", CharacterStyle.INDIAN, BodyType.ATHLETIC, FacialStructure.ANGULAR, HairStyle.SHORT_TEXTURED, OutfitStyle.TRADITIONAL_MODERN, 0xFFFF1E3C, 0xFF00E5FF),
    ReadymadeCharacterTemplate("tpl_maya", "Maya", CharacterStyle.GEN_Z, BodyType.SLIM, FacialStructure.OVAL, HairStyle.HIGH_PONYTAIL, OutfitStyle.STREETWEAR, 0xFFE0119D, 0xFF00E5FF),
    ReadymadeCharacterTemplate("tpl_jihoon", "Ji-Hoon", CharacterStyle.KOREAN, BodyType.SLIM, FacialStructure.HEART, HairStyle.SIDE_PART, OutfitStyle.STAGE_FIT, 0xFF8B5CF6, 0xFFE0119D),
    ReadymadeCharacterTemplate("tpl_cole", "Cole", CharacterStyle.AMERICAN, BodyType.BROAD, FacialStructure.SQUARE, HairStyle.SHORT_TEXTURED, OutfitStyle.CASUAL_HOODIE, 0xFF00E5FF, 0xFFFF1E3C),
    ReadymadeCharacterTemplate("tpl_ren", "Ren", CharacterStyle.ANIME, BodyType.SLIM, FacialStructure.ANGULAR, HairStyle.SPIKED_ANIME, OutfitStyle.TECHWEAR, 0xFFFF1E3C, 0xFF8B5CF6),
    ReadymadeCharacterTemplate("tpl_elena", "Elena", CharacterStyle.SEMI_REALISTIC, BodyType.AVERAGE, FacialStructure.ROUND, HairStyle.WAVY_MID, OutfitStyle.FORMAL_SUIT, 0xFFE0119D, 0xFF8B5CF6),
    ReadymadeCharacterTemplate("tpl_nova", "Nova", CharacterStyle.STYLIZED_3D, BodyType.COMPACT, FacialStructure.OVAL, HairStyle.CURLY_CROP, OutfitStyle.TECHWEAR, 0xFF00E5FF, 0xFFE0119D),
)
