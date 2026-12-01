package com.example.springeventsample.logging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class ControllerLoggingAspectTest {

    @RestController
    static class SampleController {
        public String succeed(String argument) {
            return "戻り値-secret";
        }

        public String fail() {
            throw new IllegalStateException("例外の内容-secret");
        }
    }

    private final SampleController controller = proxy(new SampleController());

    @Test
    void 開始と終了を出力し引数と戻り値は出力しない(CapturedOutput output) {
        assertThat(controller.succeed("引数-secret")).isEqualTo("戻り値-secret");

        assertThat(output)
                .contains("コントローラーの処理を開始します handler=SampleController.succeed")
                .contains("コントローラーの処理を終了します handler=SampleController.succeed, durationMs=")
                .doesNotContain("secret");
    }

    @Test
    void 例外の場合も終了を出力して同じ例外を送出する(CapturedOutput output) {
        assertThatThrownBy(controller::fail)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("例外の内容-secret");

        assertThat(output)
                .contains("コントローラーの処理が例外で終了します handler=SampleController.fail")
                .contains("exception=java.lang.IllegalStateException")
                .doesNotContain("secret");
    }

    private static SampleController proxy(SampleController target) {
        var factory = new AspectJProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAspect(new ControllerLoggingAspect());
        return factory.getProxy();
    }
}
