package com.thapp.gamebooster.infrastructure.adb_wireless;

import android.content.Context;
import dagger.internal.DaggerGenerated;
import dagger.internal.Factory;
import dagger.internal.Provider;
import dagger.internal.QualifierMetadata;
import dagger.internal.ScopeMetadata;
import javax.annotation.processing.Generated;

@ScopeMetadata("javax.inject.Singleton")
@QualifierMetadata("dagger.hilt.android.qualifiers.ApplicationContext")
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
public final class AdbMdnsDiscoveryManager_Factory implements Factory<AdbMdnsDiscoveryManager> {
  private final Provider<Context> contextProvider;

  private AdbMdnsDiscoveryManager_Factory(Provider<Context> contextProvider) {
    this.contextProvider = contextProvider;
  }

  @Override
  public AdbMdnsDiscoveryManager get() {
    return newInstance(contextProvider.get());
  }

  public static AdbMdnsDiscoveryManager_Factory create(Provider<Context> contextProvider) {
    return new AdbMdnsDiscoveryManager_Factory(contextProvider);
  }

  public static AdbMdnsDiscoveryManager newInstance(Context context) {
    return new AdbMdnsDiscoveryManager(context);
  }
}
