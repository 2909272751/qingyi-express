package com.qingyi.express.tests;

/** 宿主机运行模拟菜鸟网关（绑定 0.0.0.0），供模拟器 debug 包通过 10.0.2.2 访问。 */
public final class MockGatewayMain {
    public static void main(String[] args) throws Exception {
        MockCainiaoGateway gw = new MockCainiaoGateway("0.0.0.0");
        System.out.println("MOCK_GATEWAY_READY port=" + gw.port());
        System.out.flush();
        Thread.sleep(Long.MAX_VALUE);
    }
}
