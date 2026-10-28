package com.reality.core.realityobject;

/**
 * Defines the physical collision model of a Reality Object.
 */
public enum CollisionType {
    /**
     * Pass-through object with no physical collision.
     */
    NONE,

    /**
     * Standard 1x1x1 cube block collision.
     */
    FULL_BLOCK,

    /**
     * Custom bounding box (AABB) specified in the collision descriptor.
     */
    CUSTOM_BOX
}
