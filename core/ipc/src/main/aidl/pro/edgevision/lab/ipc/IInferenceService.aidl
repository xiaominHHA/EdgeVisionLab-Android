package pro.edgevision.lab.ipc;
import pro.edgevision.lab.ipc.IInferenceCallback;
oneway interface IInferenceService {
    void infer(long id, long sentAtNs, int callerPid, long deadlineMs, in byte[] padBgr, in byte[] alignedRgb, IInferenceCallback callback);
}
