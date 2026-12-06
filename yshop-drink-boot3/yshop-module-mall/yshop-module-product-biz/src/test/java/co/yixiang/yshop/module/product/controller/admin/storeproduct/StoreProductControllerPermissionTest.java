package co.yixiang.yshop.module.product.controller.admin.storeproduct;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class StoreProductControllerPermissionTest {

    @Test
    void everyProductManagementEndpointKeepsItsExistingPermission() {
        Map<String, String> permissions = Map.of(
                "updateStoreProduct", "shop:store-product:update",
                "deleteStoreProduct", "shop:store-product:delete",
                "getStoreProduct", "shop:store-product:query",
                "getStoreProductList", "shop:store-product:query",
                "getStoreProductPage", "shop:store-product:query",
                "exportStoreProductExcel", "shop:store-product:export",
                "info", "shop:store-product:query",
                "isFormatAttr", "shop:store-product:query",
                "onSale", "shop:store-product:update");

        for (Map.Entry<String, String> entry : permissions.entrySet()) {
            Method method = find(entry.getKey());
            PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
            assertNotNull(annotation, () -> entry.getKey() + " must keep method security");
            assertEquals("@ss.hasPermission('" + entry.getValue() + "')", annotation.value(),
                    () -> entry.getKey() + " permission changed unexpectedly");
        }
    }

    @Test
    void fullProductSaveChecksPermissionForItsActualCreateOrEditOperation() {
        String expression = find("createStoreProduct").getAnnotation(PreAuthorize.class).value();
        var parser = new org.springframework.expression.spel.standard.SpelExpressionParser();
        var context = new org.springframework.expression.spel.support.StandardEvaluationContext();
        var dto = new co.yixiang.yshop.module.product.service.storeproduct.dto.StoreProductDto();
        var requested = new java.util.ArrayList<String>();
        var security = org.mockito.Mockito.mock(co.yixiang.yshop.framework.security.core.service.SecurityFrameworkService.class);
        org.mockito.Mockito.when(security.hasPermission(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(call -> { requested.add(call.getArgument(0)); return true; });
        context.setBeanResolver((ctx, name) -> security);
        context.setVariable("p0", dto);
        assertEquals(true, parser.parseExpression(expression).getValue(context));
        assertEquals("shop:store-product:create", requested.get(0));
        dto.setId(123L);
        assertEquals(true, parser.parseExpression(expression).getValue(context));
        assertEquals("shop:store-product:update", requested.get(1));
        org.mockito.Mockito.when(security.hasPermission("shop:store-product:update")).thenReturn(false);
        assertEquals(false, parser.parseExpression(expression).getValue(context));
    }

    private Method find(String name) {
        return java.util.Arrays.stream(StoreProductController.class.getDeclaredMethods())
                .filter(method -> method.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing controller method: " + name));
    }
}
