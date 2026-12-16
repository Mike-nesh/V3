package com.thapp.gamebooster.privileged.root;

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
public final class RootLibsuShell_Factory implements Factory<RootLibsuShell> {
  @Override
  public RootLibsuShell get() {
    return newInstance();
  }

  public static RootLibsuShell_Factory create() {
    return InstanceHolder.INSTANCE;
  }

  public static RootLibsuShell newInstance() {
    return new RootLibsuShell();
  }

  private static final class InstanceHolder {
    static final RootLibsuShell_Factory INSTANCE = new RootLibsuShell_Factory();
  }
}
