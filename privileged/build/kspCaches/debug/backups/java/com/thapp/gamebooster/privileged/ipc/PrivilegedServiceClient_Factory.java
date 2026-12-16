package com.thapp.gamebooster.privileged.ipc;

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
public final class PrivilegedServiceClient_Factory implements Factory<PrivilegedServiceClient> {
  private final Provider<Context> contextProvider;

  private PrivilegedServiceClient_Factory(Provider<Context> contextProvider) {
    this.contextProvider = contextProvider;
  }

  @Override
  public PrivilegedServiceClient get() {
    return newInstance(contextProvider.get());
  }

  public static PrivilegedServiceClient_Factory create(Provider<Context> contextProvider) {
    return new PrivilegedServiceClient_Factory(contextProvider);
  }

  public static PrivilegedServiceClient newInstance(Context context) {
    return new PrivilegedServiceClient(context);
  }
}
