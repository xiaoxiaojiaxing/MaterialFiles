/*
 * This file is auto-generated.  DO NOT MODIFY.
 * Using: C:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\build-tools-install\\android-sdk\\build-tools\\36.0.0\\aidl.exe -pC:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\build-tools-install\\android-sdk\\platforms\\android-36\\framework.aidl -oC:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\MaterialFiles\\plugin-sample\\app\\build\\generated\\aidl_source_output_dir\\debug\\out -IC:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\MaterialFiles\\plugin-sample\\app\\src\\main\\aidl -IC:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\MaterialFiles\\plugin-sample\\app\\src\\debug\\aidl -dC:\\Users\\WINPC\\AppData\\Local\\Temp\\aidl7501708299177945103.d C:\\Users\\WINPC\\WorkBuddy\\2026-11-30-19-47-07\\MaterialFiles\\plugin-sample\\app\\src\\main\\aidl\\me\\zhanghai\\android\\files\\plugin\\api\\IPluginCallback.aidl
 *
 * DO NOT CHECK THIS FILE INTO A CODE TREE (e.g. git, etc..).
 * ALWAYS GENERATE THIS FILE FROM UPDATED AIDL COMPILER
 * AS A BUILD INTERMEDIATE ONLY. THIS IS NOT SOURCE CODE.
 */
package me.zhanghai.android.files.plugin.api;
public interface IPluginCallback extends android.os.IInterface
{
  /** Default implementation for IPluginCallback. */
  public static class Default implements me.zhanghai.android.files.plugin.api.IPluginCallback
  {
    /** 进度上报（0-100；message 可为空或人类可读的阶段描述）。 */
    @Override public void onProgress(int percent, java.lang.String message) throws android.os.RemoteException
    {
    }
    /** 成功结束，携带结果 JSON（结构由具体动作定义，见 API 文档）。 */
    @Override public void onResult(java.lang.String json) throws android.os.RemoteException
    {
    }
    /**
     * 失败结束。
     * @param code 错误码（PluginContract.ERR_* 或插件自定义负值）
     * @param message 人类可读错误描述
     */
    @Override public void onError(int code, java.lang.String message) throws android.os.RemoteException
    {
    }
    @Override
    public android.os.IBinder asBinder() {
      return null;
    }
  }
  /** Local-side IPC implementation stub class. */
  public static abstract class Stub extends android.os.Binder implements me.zhanghai.android.files.plugin.api.IPluginCallback
  {
    /** Construct the stub and attach it to the interface. */
    @SuppressWarnings("this-escape")
    public Stub()
    {
      this.attachInterface(this, DESCRIPTOR);
    }
    /**
     * Cast an IBinder object into an me.zhanghai.android.files.plugin.api.IPluginCallback interface,
     * generating a proxy if needed.
     */
    public static me.zhanghai.android.files.plugin.api.IPluginCallback asInterface(android.os.IBinder obj)
    {
      if ((obj==null)) {
        return null;
      }
      android.os.IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
      if (((iin!=null)&&(iin instanceof me.zhanghai.android.files.plugin.api.IPluginCallback))) {
        return ((me.zhanghai.android.files.plugin.api.IPluginCallback)iin);
      }
      return new me.zhanghai.android.files.plugin.api.IPluginCallback.Stub.Proxy(obj);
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
        case TRANSACTION_onProgress:
        {
          int _arg0;
          _arg0 = data.readInt();
          java.lang.String _arg1;
          _arg1 = data.readString();
          this.onProgress(_arg0, _arg1);
          reply.writeNoException();
          break;
        }
        case TRANSACTION_onResult:
        {
          java.lang.String _arg0;
          _arg0 = data.readString();
          this.onResult(_arg0);
          reply.writeNoException();
          break;
        }
        case TRANSACTION_onError:
        {
          int _arg0;
          _arg0 = data.readInt();
          java.lang.String _arg1;
          _arg1 = data.readString();
          this.onError(_arg0, _arg1);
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
    private static class Proxy implements me.zhanghai.android.files.plugin.api.IPluginCallback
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
      /** 进度上报（0-100；message 可为空或人类可读的阶段描述）。 */
      @Override public void onProgress(int percent, java.lang.String message) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _data.writeInt(percent);
          _data.writeString(message);
          boolean _status = mRemote.transact(Stub.TRANSACTION_onProgress, _data, _reply, 0);
          _reply.readException();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
      }
      /** 成功结束，携带结果 JSON（结构由具体动作定义，见 API 文档）。 */
      @Override public void onResult(java.lang.String json) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _data.writeString(json);
          boolean _status = mRemote.transact(Stub.TRANSACTION_onResult, _data, _reply, 0);
          _reply.readException();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
      }
      /**
       * 失败结束。
       * @param code 错误码（PluginContract.ERR_* 或插件自定义负值）
       * @param message 人类可读错误描述
       */
      @Override public void onError(int code, java.lang.String message) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _data.writeInt(code);
          _data.writeString(message);
          boolean _status = mRemote.transact(Stub.TRANSACTION_onError, _data, _reply, 0);
          _reply.readException();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
      }
    }
    static final int TRANSACTION_onProgress = (android.os.IBinder.FIRST_CALL_TRANSACTION + 0);
    static final int TRANSACTION_onResult = (android.os.IBinder.FIRST_CALL_TRANSACTION + 1);
    static final int TRANSACTION_onError = (android.os.IBinder.FIRST_CALL_TRANSACTION + 2);
  }
  /** @hide */
  public static final java.lang.String DESCRIPTOR = "me.zhanghai.android.files.plugin.api.IPluginCallback";
  /** 进度上报（0-100；message 可为空或人类可读的阶段描述）。 */
  public void onProgress(int percent, java.lang.String message) throws android.os.RemoteException;
  /** 成功结束，携带结果 JSON（结构由具体动作定义，见 API 文档）。 */
  public void onResult(java.lang.String json) throws android.os.RemoteException;
  /**
   * 失败结束。
   * @param code 错误码（PluginContract.ERR_* 或插件自定义负值）
   * @param message 人类可读错误描述
   */
  public void onError(int code, java.lang.String message) throws android.os.RemoteException;
}
