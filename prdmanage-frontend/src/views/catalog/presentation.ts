import type { ProductType } from '../../api/catalog'

export const productTypes = { HARDWARE: '硬件产品', SOFTWARE: '软件产品' }
export const softwareTypes = { EMBEDDED: '嵌入式软件', PLATFORM: '平台软件', INTEGRATION_SERVICE: '集成服务' }
export const productStatuses = { ACTIVE: '启用', DISABLED: '停用' }
export const modelStatuses = { UNRELEASED: '未发布', ON_SALE: '在售', END_OF_PRODUCTION: '已停产', OFF_SALE: '已下架' }
export const productSorts = { '': '最近更新', 'name,ASC': '产品名称升序', 'productNo,ASC': '产品编号升序' }
export const deviceSorts = { '': '最近更新', 'name,ASC': '设备名称升序', 'modelNo,ASC': '型号升序' }

export function catalogType(path: string): ProductType {
  return path.startsWith('/software-products/') ? 'SOFTWARE' : 'HARDWARE'
}
