/*
 * This file is auto-generated.  DO NOT MODIFY.
 * Using: C:\\Users\\carsh\\AppData\\Local\\Android\\Sdk\\build-tools\\36.0.0\\aidl.exe -pC:\\Users\\carsh\\AppData\\Local\\Android\\Sdk\\platforms\\android-37.1\\framework.aidl -oC:\\Users\\carsh\\OneDrive\\Desktop\\Claude\\ fases\\ terminadas\\Codigopuro\\privileged\\build\\generated\\aidl_source_output_dir\\debug\\out -IC:\\Users\\carsh\\OneDrive\\Desktop\\Claude\\ fases\\ terminadas\\Codigopuro\\privileged\\src\\main\\aidl -IC:\\Users\\carsh\\OneDrive\\Desktop\\Claude\\ fases\\ terminadas\\Codigopuro\\privileged\\src\\debug\\aidl -IC:\\Users\\carsh\\.gradle\\caches\\9.9.2\\transforms\\bd44b240cb280c7a23693b632b44e9bd\\transformed\\core-1.19.1\\aidl -IC:\\Users\\carsh\\.gradle\\caches\\9.9.2\\transforms\\1ceff752e4d0b46c119663680ca77dc8\\transformed\\versionedparcelable-1.1.1\\aidl -dC:\\Users\\carsh\\AppData\\Local\\Temp\\aidl9802341787182550185.d C:\\Users\\carsh\\OneDrive\\Desktop\\Claude\\ fases\\ terminadas\\Codigopuro\\privileged\\src\\main\\aidl\\com\\thapp\\gamebooster\\privileged\\ipc\\ICommandService.aidl
 *
 * DO NOT CHECK THIS FILE INTO A CODE TREE (e.g. git, etc..).
 * ALWAYS GENERATE THIS FILE FROM UPDATED AIDL COMPILER
 * AS A BUILD INTERMEDIATE ONLY. THIS IS NOT SOURCE CODE.
 */
package com.thapp.gamebooster.privileged.ipc;
public interface ICommandService extends android.os.IInterface
{
  /** Default implementation for ICommandService. */
  public static class Default implements com.thapp.gamebooster.privileged.ipc.ICommandService
  {
    @Override public java.lang.String[] execute(byte[] command, long timeoutMillis) throws android.os.RemoteException
    {
      return null;
    }
    @Override public void destroy() throws android.os.RemoteException
    {
    }
    @Override
    public android.os.IBinder asBinder() {
      return null;
    }
  }
  /** Local-side IPC implementation stub class. */
  public static abstract class Stub extends android.os.Binder implements com.thapp.gamebooster.privileged.ipc.ICommandService
  {
    /** Construct the stub and attach it to the interface. */
    @SuppressWarnings("this-escape")
    public Stub()
    {
      this.attachInterface(this, DESCRIPTOR);
    }
    /**
     * Cast an IBinder object into an com.thapp.gamebooster.privileged.ipc.ICommandService interface,
     * generating a proxy if needed.
     */
    public static com.thapp.gamebooster.privileged.ipc.ICommandService asInterface(android.os.IBinder obj)
    {
      if ((obj==null)) {
        return null;
      }
      android.os.IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
      if (((iin!=null)&&(iin instanceof com.thapp.gamebooster.privileged.ipc.ICommandService))) {
        return ((com.thapp.gamebooster.privileged.ipc.ICommandService)iin);
      }
      return new com.thapp.gamebooster.privileged.ipc.ICommandService.Stub.Proxy(obj);
    }
    @Override public android.os.IBinder asBinder()
    {
      return this;
    }
    @Override public boolean onTransact(int code, android.os.Parcel data, android.os.Parcel reply, int flags) throws android.os.RemoteException
    {
      java.lang.String descriptor = DESCRIPTOR;
      if (code >= android.os.IBinder.FIRST_CALL_TRANSACTION && code <= android.os.IBinder.LAST_CALL_TRANSACTION) {
        data.enforceInterface(descriptor);
      }
      if (code == INTERFACE_TRANSACTION) {
        reply.writeString(descriptor);
        return true;
      }
      switch (code)
      {
        case TRANSACTION_execute:
        {
          byte[] _arg0;
          _arg0 = data.createByteArray();
          long _arg1;
          _arg1 = data.readLong();
          java.lang.String[] _result = this.execute(_arg0, _arg1);
          reply.writeNoException();
          reply.writeStringArray(_result);
          break;
        }
        case TRANSACTION_destroy:
        {
          this.destroy();
          reply.writeNoException();
          break;
        }
        default:
        {
          return super.onTransact(code, data, reply, flags);
        }
      }
      return true;
    }
    private static class Proxy implements com.thapp.gamebooster.privileged.ipc.ICommandService
    {
      private android.os.IBinder mRemote;
      Proxy(android.os.IBinder remote)
      {
        mRemote = remote;
      }
      @Override public android.os.IBinder asBinder()
      {
        return mRemote;
      }
      public java.lang.String getInterfaceDescriptor()
      {
        return DESCRIPTOR;
      }
      @Override public java.lang.String[] execute(byte[] command, long timeoutMillis) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        java.lang.String[] _result;
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _data.writeByteArray(command);
          _data.writeLong(timeoutMillis);
          boolean _status = mRemote.transact(Stub.TRANSACTION_execute, _data, _reply, 0);
          _reply.readException();
          _result = _reply.createStringArray();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
        return _result;
      }
      @Override public void destroy() throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          boolean _status = mRemote.transact(Stub.TRANSACTION_destroy, _data, _reply, 0);
          _reply.readException();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
      }
    }
    static final int TRANSACTION_execute = (android.os.IBinder.FIRST_CALL_TRANSACTION + 0);
    static final int TRANSACTION_destroy = (android.os.IBinder.FIRST_CALL_TRANSACTION + 16777114);
  }
  /** @hide */
  public static final java.lang.String DESCRIPTOR = "com.thapp.gamebooster.privileged.ipc.ICommandService";
  public java.lang.String[] execute(byte[] command, long timeoutMillis) throws android.os.RemoteException;
  public void destroy() throws android.os.RemoteException;
}
