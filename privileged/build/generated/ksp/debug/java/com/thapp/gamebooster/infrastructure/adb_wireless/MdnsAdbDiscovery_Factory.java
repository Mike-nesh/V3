package com.thapp.gamebooster.infrastructure.adb_wireless;

import dagger.internal.DaggerGenerated;
import dagger.internal.Factory;
import dagger.internal.Provider;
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
public final class MdnsAdbDiscovery_Factory implements Factory<MdnsAdbDiscovery> {
  private final Provider<AdbMdnsDiscoveryManager> delegateProvider;

  private MdnsAdbDiscovery_Factory(Provider<AdbMdnsDiscoveryManager> delegateProvider) {
    this.delegateProvider = delegateProvider;
  }

  @Override
  public MdnsAdbDiscovery get() {
    return newInstance(delegateProvider.get());
  }

  public static MdnsAdbDiscovery_Factory create(
      Provider<AdbMdnsDiscoveryManager> delegateProvider) {
    return new MdnsAdbDiscovery_Factory(delegateProvider);
  }

  public static MdnsAdbDiscovery newInstance(AdbMdnsDiscoveryManager delegate) {
    return new MdnsAdbDiscovery(delegate);
  }
}
