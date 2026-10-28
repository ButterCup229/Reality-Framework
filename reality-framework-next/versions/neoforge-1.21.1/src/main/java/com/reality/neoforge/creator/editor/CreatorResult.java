package com.reality.neoforge.creator.editor;

import java.util.UUID;

/** Authoring result returned to the caller, without knowledge of a screen or transport. */
public record CreatorResult(UUID id, boolean success, String message, String snapshot) {}
