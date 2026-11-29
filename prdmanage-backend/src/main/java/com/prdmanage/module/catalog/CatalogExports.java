package com.prdmanage.module.catalog;

import static com.prdmanage.module.catalog.CatalogTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.export.ExportAdapter;
import com.prdmanage.module.export.ExportRequest;
import com.prdmanage.module.export.ExportResource;
import java.util.Arrays;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class CatalogExports {

    @Bean
    ExportAdapter productsExport(ProductMapper mapper) {
        return new ExportAdapter() {
            @Override
            public ExportResource resource() { return ExportResource.PRODUCTS; }

            @Override
            public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
                var input = request.filters();
                var filters = new ProductFilters(CatalogQuery.text(input, "q"),
                        CatalogQuery.value(input, "productType", ProductType.class),
                        CatalogQuery.value(input, "softwareType", SoftwareType.class),
                        CatalogQuery.value(input, "status", Status.class));
                var rows = mapper.list(mapper.selection(actor, filters), CatalogQuery.exportSort(request.sort()), offset, limit).stream()
                        .<List<?>>map(row -> Arrays.asList(row.productNo(), row.name(), row.productType(), row.softwareType(),
                                row.status(), row.maintainerName(), row.currentVersionNo(), row.releasedOn(), row.updateTime()))
                        .toList();
                return new ExportRows(List.of("产品编号", "产品名称", "产品类别", "软件类型", "状态",
                        "维护者", "当前版本", "发布日期", "更新时间"), rows);
            }
        };
    }

    @Bean
    ExportAdapter deviceModelsExport(DeviceMapper mapper) {
        return new ExportAdapter() {
            @Override
            public ExportResource resource() { return ExportResource.DEVICE_MODELS; }

            @Override
            public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
                var input = request.filters();
                var filters = new DeviceFilters(CatalogQuery.text(input, "q"), CatalogQuery.id(input, "productId"),
                        CatalogQuery.id(input, "softwareProductId"), CatalogQuery.value(input, "status", ModelStatus.class));
                var rows = mapper.list(mapper.selection(actor, filters), CatalogQuery.exportSort(request.sort()), offset, limit).stream()
                        .<List<?>>map(row -> Arrays.asList(row.modelNo(), row.name(), row.internalModelNo(), row.productName(),
                                row.status(), row.releasedOn(), row.discontinuedOn(), row.maintainerName(), row.updateTime()))
                        .toList();
                return new ExportRows(List.of("型号编号", "设备名称", "内部型号", "所属产品", "销售状态",
                        "发布日期", "停产日期", "维护者", "更新时间"), rows);
            }
        };
    }
}
