package com.thapp.gamebooster.privileged.root;

import android.content.Context;
import com.thapp.gamebooster.privileged.ipc.PrivilegedServiceClient;
import com.thapp.gamebooster.privileged.security.GameIntegrityGuard;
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
public final class RootEngine_Factory implements Factory<RootEngine> {
  private final Provider<Context> contextProvider;

  private final Provider<RootValidator> validatorProvider;

  private final Provider<PrivilegedServiceClient> clientProvider;

  private final Provider<RootLibsuShell> shellProvider;

  private final Provider<GameIntegrityGuard> integrityGuardProvider;

  private RootEngine_Factory(Provider<Context> contextProvider,
      Provider<RootValidator> validatorProvider, Provider<PrivilegedServiceClient> clientProvider,
      Provider<RootLibsuShell> shellProvider, Provider<GameIntegrityGuard> integrityGuardProvider) {
    this.contextProvider = contextProvider;
    this.validatorProvider = validatorProvider;
    this.clientProvider = clientProvider;
    this.shellProvider = shellProvider;
    this.integrityGuardProvider = integrityGuardProvider;
  }

  @Override
  public RootEngine get() {
    return newInstance(contextProvider.get(), validatorProvider.get(), clientProvider.get(), shellProvider.get(), integrityGuardProvider.get());
  }

  public static RootEngine_Factory create(Provider<Context> contextProvider,
      Provider<RootValidator> validatorProvider, Provider<PrivilegedServiceClient> clientProvider,
      Provider<RootLibsuShell> shellProvider, Provider<GameIntegrityGuard> integrityGuardProvider) {
    return new RootEngine_Factory(contextProvider, validatorProvider, clientProvider, shellProvider, integrityGuardProvider);
  }

  public static RootEngine newInstance(Context context, RootValidator validator,
      PrivilegedServiceClient client, RootLibsuShell shell, GameIntegrityGuard integrityGuard) {
    return new RootEngine(context, validator, client, shell, integrityGuard);
  }
}
