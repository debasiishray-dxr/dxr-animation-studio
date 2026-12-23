package studio.dxr.animation.d3

import com.squareup.moshi.JsonClass

enum class HumanoidBone(
    val label: String,
    val group: String,
    val parentBone: HumanoidBone?,
    val restLocalPos: Vec3,
    val minRotDeg: Vec3,
    val maxRotDeg: Vec3,
) {
    ROOT("Root", "Core", null, Vec3(0f, 0f, 0f), Vec3(-180f, -180f, -180f), Vec3(180f, 180f, 180f)),
    HIPS("Hips", "Core", ROOT, Vec3(0f, 0.92f, 0f), Vec3(-45f, -60f, -45f), Vec3(45f, 60f, 45f)),
    SPINE("Spine", "Core", HIPS, Vec3(0f, 0.14f, 0f), Vec3(-40f, -45f, -35f), Vec3(50f, 45f, 35f)),
    CHEST("Chest", "Core", SPINE, Vec3(0f, 0.18f, 0f), Vec3(-35f, -45f, -30f), Vec3(40f, 45f, 30f)),
    NECK("Neck", "Head", CHEST, Vec3(0f, 0.22f, 0f), Vec3(-40f, -55f, -30f), Vec3(40f, 55f, 30f)),
    HEAD("Head", "Head", NECK, Vec3(0f, 0.12f, 0f), Vec3(-45f, -75f, -35f), Vec3(45f, 75f, 35f)),

    LEFT_SHOULDER("L Shoulder", "Left Arm", CHEST, Vec3(0.10f, 0.17f, 0f), Vec3(-25f, -30f, -20f), Vec3(25f, 30f, 35f)),
    LEFT_UPPER_ARM("L Upper Arm", "Left Arm", LEFT_SHOULDER, Vec3(0.10f, -0.02f, 0f), Vec3(-120f, -90f, -110f), Vec3(150f, 90f, 90f)),
    LEFT_LOWER_ARM("L Lower Arm", "Left Arm", LEFT_UPPER_ARM, Vec3(0f, -0.28f, 0f), Vec3(-145f, -25f, -25f), Vec3(5f, 25f, 25f)),
    LEFT_HAND("L Hand", "Left Arm", LEFT_LOWER_ARM, Vec3(0f, -0.25f, 0f), Vec3(-70f, -40f, -55f), Vec3(70f, 40f, 55f)),

    RIGHT_SHOULDER("R Shoulder", "Right Arm", CHEST, Vec3(-0.10f, 0.17f, 0f), Vec3(-25f, -30f, -35f), Vec3(25f, 30f, 20f)),
    RIGHT_UPPER_ARM("R Upper Arm", "Right Arm", RIGHT_SHOULDER, Vec3(-0.10f, -0.02f, 0f), Vec3(-120f, -90f, -90f), Vec3(150f, 90f, 110f)),
    RIGHT_LOWER_ARM("R Lower Arm", "Right Arm", RIGHT_UPPER_ARM, Vec3(0f, -0.28f, 0f), Vec3(-145f, -25f, -25f), Vec3(5f, 25f, 25f)),
    RIGHT_HAND("R Hand", "Right Arm", RIGHT_LOWER_ARM, Vec3(0f, -0.25f, 0f), Vec3(-70f, -40f, -55f), Vec3(70f, 40f, 55f)),

    LEFT_UPPER_LEG("L Upper Leg", "Left Leg", HIPS, Vec3(0.10f, -0.06f, 0f), Vec3(-120f, -45f, -40f), Vec3(55f, 45f, 50f)),
    LEFT_LOWER_LEG("L Lower Leg", "Left Leg", LEFT_UPPER_LEG, Vec3(0f, -0.40f, 0f), Vec3(0f, -15f, -10f), Vec3(145f, 15f, 10f)),
    LEFT_FOOT("L Foot", "Left Leg", LEFT_LOWER_LEG, Vec3(0f, -0.40f, 0.04f), Vec3(-50f, -30f, -25f), Vec3(55f, 30f, 25f)),

    RIGHT_UPPER_LEG("R Upper Leg", "Right Leg", HIPS, Vec3(-0.10f, -0.06f, 0f), Vec3(-120f, -45f, -50f), Vec3(55f, 45f, 40f)),
    RIGHT_LOWER_LEG("R Lower Leg", "Right Leg", RIGHT_UPPER_LEG, Vec3(0f, -0.40f, 0f), Vec3(0f, -15f, -10f), Vec3(145f, 15f, 10f)),
    RIGHT_FOOT("R Foot", "Right Leg", RIGHT_LOWER_LEG, Vec3(0f, -0.40f, 0.04f), Vec3(-50f, -30f, -25f), Vec3(55f, 30f, 25f)),
    ;

    fun clampRotation(rotDeg: Vec3): Vec3 = Vec3(
        x = rotDeg.x.coerceIn(minRotDeg.x, maxRotDeg.x),
        y = rotDeg.y.coerceIn(minRotDeg.y, maxRotDeg.y),
        z = rotDeg.z.coerceIn(minRotDeg.z, maxRotDeg.z),
    )
}

@JsonClass(generateAdapter = true)
data class BoneTransform(
    val posX: Float = 0f,
    val posY: Float = 0f,
    val posZ: Float = 0f,
    val rotXDeg: Float = 0f,
    val rotYDeg: Float = 0f,
    val rotZDeg: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val scaleZ: Float = 1f,
) {
    fun position(): Vec3 = Vec3(posX, posY, posZ)
    fun rotationDeg(): Vec3 = Vec3(rotXDeg, rotYDeg, rotZDeg)
    fun scale(): Vec3 = Vec3(scaleX, scaleY, scaleZ)
}

@JsonClass(generateAdapter = true)
data class SkeletonPose(
    val bones: Map<String, BoneTransform> = emptyMap(),
    val enforceJointLimits: Boolean = true,
) {
    fun transformFor(bone: HumanoidBone): BoneTransform = bones[bone.name] ?: BoneTransform()

    fun withBoneTransform(bone: HumanoidBone, transform: BoneTransform): SkeletonPose {
        val clamped = if (enforceJointLimits) {
            val c = bone.clampRotation(transform.rotationDeg())
            transform.copy(rotXDeg = c.x, rotYDeg = c.y, rotZDeg = c.z)
        } else transform
        return copy(bones = bones + (bone.name to clamped))
    }

    fun reset(): SkeletonPose = copy(bones = emptyMap())
}

data class BoneDefinition(
    val bone: HumanoidBone,
    val name: String,
    val parentBone: HumanoidBone?,
    val localRestPos: Vec3,
    val inverseBindMatrix: Mat4,
    val minRotDeg: Vec3,
    val maxRotDeg: Vec3,
)

data class BoneMappingReport(
    val mappedBones: Map<HumanoidBone, String>,
    val unmappedNodeNames: List<String>,
) {
    val mappedCount: Int get() = mappedBones.size
    val totalStandardBones: Int get() = HumanoidBone.entries.size
    val coverageRatio: Float get() = if (totalStandardBones == 0) 0f else mappedCount.toFloat() / totalStandardBones.toFloat()
}

object DxrHumanoidRig {

    /**
     * Builds the configurable standard 20-bone humanoid skeleton with exact computed inverse bind matrices.
     */
    fun buildStandardSkeleton(customOffsets: Map<HumanoidBone, Vec3> = emptyMap()): List<BoneDefinition> {
        val worldBind = mutableMapOf<HumanoidBone, Mat4>()
        val defs = ArrayList<BoneDefinition>(HumanoidBone.entries.size)
        for (bone in HumanoidBone.entries) {
            val localPos = customOffsets[bone] ?: bone.restLocalPos
            val localMat = Mat4.trs(localPos, Quat.IDENTITY, Vec3.ONE)
            val parentWorld = bone.parentBone?.let { worldBind[it] } ?: Mat4.IDENTITY
            val worldMat = parentWorld * localMat
            worldBind[bone] = worldMat
            val ibm = worldMat.invert() ?: Mat4.IDENTITY
            defs.add(
                BoneDefinition(
                    bone = bone,
                    name = bone.label,
                    parentBone = bone.parentBone,
                    localRestPos = localPos,
                    inverseBindMatrix = ibm,
                    minRotDeg = bone.minRotDeg,
                    maxRotDeg = bone.maxRotDeg,
                ),
            )
        }
        return defs
    }

    /**
     * Forward kinematics: computes world-space transform matrix for every bone respecting parent-child inheritance.
     */
    fun computeWorldMatrices(
        pose: SkeletonPose,
        skeleton: List<BoneDefinition> = buildStandardSkeleton(),
    ): Map<HumanoidBone, Mat4> {
        val world = mutableMapOf<HumanoidBone, Mat4>()
        for (def in skeleton) {
            val bt = pose.transformFor(def.bone)
            val rot = if (pose.enforceJointLimits) def.bone.clampRotation(bt.rotationDeg()) else bt.rotationDeg()
            val local = Mat4.trsEulerDeg(
                translation = def.localRestPos + bt.position(),
                rotDeg = rot,
                scale = bt.scale(),
            )
            val parentMat = def.parentBone?.let { world[it] } ?: Mat4.IDENTITY
            world[def.bone] = parentMat * local
        }
        return world
    }

    /**
     * Linear Blend Skinning palette matrices: skinMatrix = worldBoneMatrix * inverseBindMatrix.
     */
    fun computeSkinMatrices(
        pose: SkeletonPose,
        skeleton: List<BoneDefinition> = buildStandardSkeleton(),
    ): Map<HumanoidBone, Mat4> {
        val world = computeWorldMatrices(pose, skeleton)
        return skeleton.associate { def ->
            val wm = world[def.bone] ?: Mat4.IDENTITY
            def.bone to (wm * def.inverseBindMatrix)
        }
    }

    fun computeBoneWorldSegments(
        pose: SkeletonPose,
        skeleton: List<BoneDefinition> = buildStandardSkeleton(),
    ): List<Pair<Vec3, Vec3>> {
        val world = computeWorldMatrices(pose, skeleton)
        return skeleton.mapNotNull { def ->
            val parent = def.parentBone ?: return@mapNotNull null
            val a = world[parent]?.translation() ?: return@mapNotNull null
            val b = world[def.bone]?.translation() ?: return@mapNotNull null
            a to b
        }
    }

    /**
     * Name-based auto-mapper for Mixamo, VRM, Blender, and standard glTF humanoid bone names.
     * Transparently reports mapped vs unmapped nodes without claiming automatic rigging of unrigged meshes.
     */
    fun autoMapNodeNames(
        nodeNames: List<String>,
        explicitOverrides: Map<String, String> = emptyMap(),
    ): BoneMappingReport {
        val mapped = linkedMapOf<HumanoidBone, String>()
        val usedNodes = mutableSetOf<String>()

        // Apply user explicit overrides first
        for ((boneName, nodeName) in explicitOverrides) {
            val bone = runCatching { HumanoidBone.valueOf(boneName) }.getOrNull() ?: continue
            if (nodeName in nodeNames) {
                mapped[bone] = nodeName
                usedNodes.add(nodeName)
            }
        }

        // Heuristic aliases (ordered most-specific to least-specific)
        for (raw in nodeNames) {
            if (raw in usedNodes) continue
            val matched = matchHumanoidBone(raw) ?: continue
            if (matched !in mapped) {
                mapped[matched] = raw
                usedNodes.add(raw)
            }
        }

        val unmapped = nodeNames.filterNot { it in usedNodes }
        return BoneMappingReport(mappedBones = mapped, unmappedNodeNames = unmapped)
    }

    fun matchHumanoidBone(rawName: String): HumanoidBone? {
        val n = rawName.lowercase()
            .replace("mixamorig:", "")
            .replace("mixamorig_", "")
            .replace("bip01_", "")
            .replace("def-", "")
            .replace("j_bip_c_", "")
            .replace("j_bip_l_", "left_")
            .replace("j_bip_r_", "right_")
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')

        val isLeft = n.startsWith("left_") || n.contains("_l_") || n.endsWith("_l") || n.startsWith("l_")
        val isRight = n.startsWith("right_") || n.contains("_r_") || n.endsWith("_r") || n.startsWith("r_")

        return when {
            n == "root" || n == "armature" || n == "dxr_root" -> HumanoidBone.ROOT
            n == "hips" || n == "pelvis" || n == "hip" -> HumanoidBone.HIPS
            n == "spine" || n == "spine1" || n == "spine_01" || n == "abdomen" -> HumanoidBone.SPINE
            n == "chest" || n == "upper_chest" || n == "spine2" || n == "spine_02" || n == "torso" -> HumanoidBone.CHEST
            n == "neck" -> HumanoidBone.NECK
            n == "head" -> HumanoidBone.HEAD
            isLeft && (n.contains("shoulder") || n.contains("clavicle")) -> HumanoidBone.LEFT_SHOULDER
            isRight && (n.contains("shoulder") || n.contains("clavicle")) -> HumanoidBone.RIGHT_SHOULDER
            isLeft && (n.contains("upper_arm") || n.contains("upperarm") || n.endsWith("arm")) && !n.contains("fore") && !n.contains("lower") -> HumanoidBone.LEFT_UPPER_ARM
            isRight && (n.contains("upper_arm") || n.contains("upperarm") || n.endsWith("arm")) && !n.contains("fore") && !n.contains("lower") -> HumanoidBone.RIGHT_UPPER_ARM
            isLeft && (n.contains("lower_arm") || n.contains("lowerarm") || n.contains("forearm") || n.contains("elbow")) -> HumanoidBone.LEFT_LOWER_ARM
            isRight && (n.contains("lower_arm") || n.contains("lowerarm") || n.contains("forearm") || n.contains("elbow")) -> HumanoidBone.RIGHT_LOWER_ARM
            isLeft && (n.contains("hand") || n.contains("wrist")) -> HumanoidBone.LEFT_HAND
            isRight && (n.contains("hand") || n.contains("wrist")) -> HumanoidBone.RIGHT_HAND
            isLeft && (n.contains("upper_leg") || n.contains("upleg") || n.contains("thigh")) -> HumanoidBone.LEFT_UPPER_LEG
            isRight && (n.contains("upper_leg") || n.contains("upleg") || n.contains("thigh")) -> HumanoidBone.RIGHT_UPPER_LEG
            isLeft && (n.contains("lower_leg") || n.contains("leg") || n.contains("calf") || n.contains("shin") || n.contains("knee")) && !n.contains("up") -> HumanoidBone.LEFT_LOWER_LEG
            isRight && (n.contains("lower_leg") || n.contains("leg") || n.contains("calf") || n.contains("shin") || n.contains("knee")) && !n.contains("up") -> HumanoidBone.RIGHT_LOWER_LEG
            isLeft && (n.contains("foot") || n.contains("ankle")) -> HumanoidBone.LEFT_FOOT
            isRight && (n.contains("foot") || n.contains("ankle")) -> HumanoidBone.RIGHT_FOOT
            else -> null
        }
    }
}
