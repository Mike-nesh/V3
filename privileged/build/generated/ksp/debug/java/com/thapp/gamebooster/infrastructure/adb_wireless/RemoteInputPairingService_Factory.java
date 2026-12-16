package com.thapp.gamebooster.infrastructure.adb_wireless;

import com.thapp.gamebooster.privileged.adb.NativeAdbCore;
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
public final class RemoteInputPairingService_Factory implements Factory<RemoteInputPairingService> {
  private final Provider<NativeAdbCore> nativeAdbProvider;

  private RemoteInputPairingService_Factory(Provider<NativeAdbCore> nativeAdbProvider) {
    this.nativeAdbProvider = nativeAdbProvider;
  }

  @Override
  public RemoteInputPairingService get() {
    return newInstance(nativeAdbProvider.get());
  }

  public static RemoteInputPairingService_Factory create(
      Provider<NativeAdbCore> nativeAdbProvider) {
    return new RemoteInputPairingService_Factory(nativeAdbProvider);
  }

  public static RemoteInputPairingService newInstance(NativeAdbCore nativeAdb) {
    return new RemoteInputPairingService(nativeAdb);
  }
}
