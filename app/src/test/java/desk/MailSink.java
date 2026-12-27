package desk;

import com.icegreen.greenmail.util.*;
import java.util.concurrent.CountDownLatch;

public class MailSink {
  public static void main(String[] args) throws Exception {
    var capture = new GreenMail(new ServerSetup(1028, "127.0.0.1", "smtp"));
    capture.start();
    new CountDownLatch(1).await();
  }
}
