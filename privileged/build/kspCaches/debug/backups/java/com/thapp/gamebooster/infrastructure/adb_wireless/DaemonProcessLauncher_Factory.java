package com.thapp.gamebooster.infrastructure.adb_wireless;

import android.content.Context;
import com.thapp.gamebooster.infrastructure.ipc.LocalSocketClientAdapter;
import com.thapp.gamebooster.privileged.adb.NativeAdbCore;
import com.thapp.gamebooster.privileged.root.RootEngine;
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
public final class DaemonProcessLauncher_Factory implements Factory<DaemonProcessLauncher> {
  private final Provider<Context> contextProvider;

  private final Provider<LocalSocketClientAdapter> socketProvider;

  private final Provider<RootEngine> rootEngineProvider;

  private final Provider<VerifiedDaemonBundle> bundleProvider;

  private final Provider<RemoteInputPairingService> pairingProvider;

  private final Provider<NativeAdbCore> nativeAdbProvider;

  private DaemonProcessLauncher_Factory(Provider<Context> contextProvider,
      Provider<LocalSocketClientAdapter> socketProvider, Provider<RootEngine> rootEngineProvider,
      Provider<VerifiedDaemonBundle> bundleProvider,
      Provider<RemoteInputPairingService> pairingProvider,
      Provider<NativeAdbCore> nativeAdbProvider) {
    this.contextProvider = contextProvider;
    this.socketProvider = socketProvider;
    this.rootEngineProvider = rootEngineProvider;
    this.bundleProvider = bundleProvider;
    this.pairingProvider = pairingProvider;
    this.nativeAdbProvider = nativeAdbProvider;
  }

  @Override
  public DaemonProcessLauncher get() {
    return newInstance(contextProvider.get(), socketProvider.get(), rootEngineProvider.get(), bundleProvider.get(), pairingProvider.get(), nativeAdbProvider.get());
  }

  public static DaemonProcessLauncher_Factory create(Provider<Context> contextProvider,
      Provider<LocalSocketClientAdapter> socketProvider, Provider<RootEngine> rootEngineProvider,
      Provider<VerifiedDaemonBundle> bundleProvider,
      Provider<RemoteInputPairingService> pairingProvider,
      Provider<NativeAdbCore> nativeAdbProvider) {
    return new DaemonProcessLauncher_Factory(contextProvider, socketProvider, rootEngineProvider, bundleProvider, pairingProvider, nativeAdbProvider);
  }

  public static DaemonProcessLauncher newInstance(Context context, LocalSocketClientAdapter socket,
      RootEngine rootEngine, VerifiedDaemonBundle bundle, RemoteInputPairingService pairing,
      NativeAdbCore nativeAdb) {
    return new DaemonProcessLauncher(context, socket, rootEngine, bundle, pairing, nativeAdb);
  }
}
