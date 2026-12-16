package com.thapp.gamebooster.privileged.security;

import dagger.internal.DaggerGenerated;
import dagger.internal.Factory;
import dagger.internal.QualifierMetadata;
import dagger.internal.ScopeMetadata;
import javax.annotation.processing.Generated;

@ScopeMetadata("javax.inject.Singleton")
@QualifierMetadata
@DaggerGenerated
@Generated(
    value = "dagger.internal.codegen.ComponentProcessor",
    comments = "https://dagger.dev"
)
@SuppressWarnings({
    "unchecked",
    "rawtypes",
    "KotlinInternal",
    "KotlinInternalInJava",
    "cast",
    "deprecation",
    "nullness:initialization.field.uninitialized"
})
public final class GameIntegrityGuard_Factory implements Factory<GameIntegrityGuard> {
  @Override
  public GameIntegrityGuard get() {
    return newInstance();
  }

  public static GameIntegrityGuard_Factory create() {
    return InstanceHolder.INSTANCE;
  }

  public static GameIntegrityGuard newInstance() {
    return new GameIntegrityGuard();
  }

  private static final class InstanceHolder {
    static final GameIntegrityGuard_Factory INSTANCE = new GameIntegrityGuard_Factory();
  }
}
