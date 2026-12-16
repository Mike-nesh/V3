package com.thapp.gamebooster.privileged.root;

import android.content.Context;
import com.thapp.gamebooster.privileged.ipc.PrivilegedServiceClient;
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
public final class RootValidator_Factory implements Factory<RootValidator> {
  private final Provider<Context> contextProvider;

  private final Provider<PrivilegedServiceClient> clientProvider;

  private final Provider<RootLibsuShell> shellProvider;

  private RootValidator_Factory(Provider<Context> contextProvider,
      Provider<PrivilegedServiceClient> clientProvider, Provider<RootLibsuShell> shellProvider) {
    this.contextProvider = contextProvider;
    this.clientProvider = clientProvider;
    this.shellProvider = shellProvider;
  }

  @Override
  public RootValidator get() {
    return newInstance(contextProvider.get(), clientProvider.get(), shellProvider.get());
  }

  public static RootValidator_Factory create(Provider<Context> contextProvider,
      Provider<PrivilegedServiceClient> clientProvider, Provider<RootLibsuShell> shellProvider) {
    return new RootValidator_Factory(contextProvider, clientProvider, shellProvider);
  }

  public static RootValidator newInstance(Context context, PrivilegedServiceClient client,
      RootLibsuShell shell) {
    return new RootValidator(context, client, shell);
  }
}
