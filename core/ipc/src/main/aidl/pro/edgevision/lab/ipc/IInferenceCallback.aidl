package pro.edgevision.lab.ipc;
import android.os.Bundle;
oneway interface IInferenceCallback {
    void completed(long id, in Bundle result);
}
