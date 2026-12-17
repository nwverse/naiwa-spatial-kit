package com.nwverse.spatialkit.stage

import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3

/**
 * 影院点击壳：六面碰撞墙的空心立方体，接住空场点击切换控制。默认半径 80 m（最远 50 m 座位之后、150 m 暗场穹顶
 * 之内），射线落在巨幕本身而不是巨幕前的空气墙；宿主把它挂在舞台根（pili）而非 content 根。
 */
object StageTapShell {
    fun build(
        name: String = "spatialkit_stage_tap_shell",
        radiusM: Float = CinemaStagePoseLogic.STAGE_TAP_SHELL_RADIUS_M,
        wallThicknessM: Float = 0.25f,
    ): Entity = Entity().apply {
        setName(name)
        val r = radiusM
        val span = 2f * r
        val t = wallThicknessM
        fun wall(sx: Float, sy: Float, sz: Float, x: Float, y: Float, z: Float) =
            ShapeResource.createBox(Vector3(sx, sy, sz)).offsetByTranslation(Vector3(x, y, z))
        val walls = listOf(
            wall(span, span, t, 0f, 0f, -r),
            wall(span, span, t, 0f, 0f, r),
            wall(t, span, span, -r, 0f, 0f),
            wall(t, span, span, r, 0f, 0f),
            wall(span, t, span, 0f, -r, 0f),
            wall(span, t, span, 0f, r, 0f),
        )
        components.set(InteractableComponent())
        components.set(CollisionComponent(walls, PhysicsMaterialResource()))
    }
}
