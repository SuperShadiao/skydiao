package pers.XiaoShadiao.skydiao.utils.mircosoftaccount;

import java.net.HttpURLConnection;
import java.util.Map;

public interface RealmsTokenRequest {

    Map<String, String> xsdTokenHeaders();

    String xsdUrl();

    String xsdMethod();

    String xsdBody();

    HttpURLConnection xsdConnection();
}
