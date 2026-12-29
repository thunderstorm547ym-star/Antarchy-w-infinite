package com.craisinlord.antarchy.content.hitbox;

import com.craisinlord.anthology.multipart.MultipartEntityOwner;

/**
 * Marks regular GeckoLib mobs whose multipart parts were added only for model
 * hit detection. It keeps gameplay systems that use MultipartEntityOwner as a
 * boss marker from accidentally treating every animated mob as a multipart boss.
 */
public interface GeoHitboxMultipartOwner extends MultipartEntityOwner {
}
