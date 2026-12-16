package com.thapp.gamebooster.infrastructure.ipc;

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
public final class LocalSocketClientAdapter_Factory implements Factory<LocalSocketClientAdapter> {
  @Override
  public LocalSocketClientAdapter get() {
    return newInstance();
  }

  public static LocalSocketClientAdapter_Factory create() {
    return InstanceHolder.INSTANCE;
  }

  public static LocalSocketClientAdapter newInstance() {
    return new LocalSocketClientAdapter();
  }

  private static final class InstanceHolder {
    static final LocalSocketClientAdapter_Factory INSTANCE = new LocalSocketClientAdapter_Factory();
  }
}
