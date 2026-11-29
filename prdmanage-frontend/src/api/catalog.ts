import type { Page } from './system'
import type { PrivateFile } from './file'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import { request } from '../utils/http'

export type ProductType = 'HARDWARE' | 'SOFTWARE'
export type ProductStatus = 'ACTIVE' | 'DISABLED'
export type SoftwareType = 'EMBEDDED' | 'PLATFORM' | 'INTEGRATION_SERVICE'
export type ModelStatus = 'UNRELEASED' | 'ON_SALE' | 'END_OF_PRODUCTION' | 'OFF_SALE'

interface PageQuery {
  pageNum?: number
  pageSize?: number
  sort?: string
}

interface Versioned {
  id: EntityId
  version: EntityVersion
  createTime: string
  updateTime: string
}

export interface ProductQuery extends PageQuery {
  q?: string
  productType?: ProductType
  softwareType?: SoftwareType
  status?: ProductStatus
}

export interface ProductWrite {
  name: string
  status: ProductStatus
  softwareType?: SoftwareType | null
  maintainerId: EntityId | null
  description: string
  techArchitecture?: string
  version?: EntityVersion
}

export interface Product extends Versioned, Omit<ProductWrite, 'description' | 'techArchitecture' | 'version'> {
  productNo: string
  productType: ProductType
  description: string | null
  techArchitecture: string | null
  maintainerName: string | null
  currentVersionId: EntityId | null
  currentVersionNo: string | null
  releasedOn: string | null
}

export interface VersionWrite {
  versionNo: string
  releasedOn: string | null
  changes: string
  importantNotice: string
  databaseRequirement: string
  description: string
  version?: EntityVersion
}

export interface SoftwareVersion extends Versioned, Omit<VersionWrite, 'version' | 'changes' | 'importantNotice' | 'databaseRequirement' | 'description'> {
  softwareProductId: EntityId
  changes: string | null
  importantNotice: string | null
  databaseRequirement: string | null
  description: string | null
}

export interface DeviceQuery extends PageQuery {
  q?: string
  productId?: EntityId
  softwareProductId?: EntityId
  status?: ModelStatus
}

export interface DeviceWrite {
  productId: EntityId
  name: string
  modelNo: string
  internalModelNo: string
  status: ModelStatus
  releasedOn: string | null
  discontinuedOn: string | null
  maintainerId: EntityId | null
  description: string
  version?: EntityVersion
}

export interface Device extends Versioned, Omit<DeviceWrite, 'version' | 'description' | 'internalModelNo'> {
  productNo: string
  productName: string
  internalModelNo: string | null
  description: string | null
  maintainerName: string | null
  thumbnailFileId: EntityId | null
  thumbnailImageId: EntityId | null
}

export interface ModelImage extends PrivateFile {
  id: EntityId
  sortOrder: number
  widthPx: number
  heightPx: number
  createTime: string
}

export interface Compatibility {
  softwareVersionId: EntityId
  softwareProductId: EntityId
  softwareProductName: string
  versionNo: string
  releasedOn: string | null
  description: string | null
}

export interface IssueLink {
  id: EntityId
  issueNo: string
  title: string
  type: 'REQUIREMENT' | 'BUG'
  status: 'UNASSIGNED' | 'IN_PROGRESS' | 'RESOLVED' | 'CLOSED'
  updateTime: string
}

export interface InstalledDevice {
  id: EntityId
  projectId: EntityId
  projectName: string
  name: string
  location: string | null
  serialNo: string | null
  status: 'ACTIVE' | 'DISABLED'
  warrantyExpiresOn: string | null
}

export function productPath(type: ProductType, id?: EntityId) {
  return (type === 'HARDWARE' ? '/products/hardware' : '/software-products') + (id ? '/' + id : '')
}

function devicePath(id?: EntityId) {
  return '/device-models' + (id ? '/' + id : '')
}

export const catalogApi = {
  products: (params: ProductQuery) => request<Page<Product>>({ url: '/products', params }),
  product: (type: ProductType, id: EntityId) => request<Product>({ url: productPath(type, id) }),
  saveProduct: (type: ProductType, data: ProductWrite, id?: EntityId) =>
    request<Product>({ url: productPath(type, id), method: id ? 'put' : 'post', data }),
  related: (type: ProductType, id: EntityId) => request<Product[]>({ url: productPath(type, id) + '/related' }),
  productIssues: (type: ProductType, id: EntityId, params: PageQuery) =>
    request<Page<IssueLink>>({ url: productPath(type, id) + '/issues', params }),
  versions: (id: EntityId) => request<SoftwareVersion[]>({ url: productPath('SOFTWARE', id) + '/versions' }),
  saveVersion: (id: EntityId, data: VersionWrite, versionId?: EntityId) =>
    request<SoftwareVersion>({ url: productPath('SOFTWARE', id) + '/versions' + (versionId ? '/' + versionId : ''),
      method: versionId ? 'put' : 'post', data }),
  publish: (id: EntityId, versionId: EntityId, data: { version: EntityVersion; releasedOn: string }) =>
    request<Product>({ url: productPath('SOFTWARE', id) + '/versions/' + versionId + '/publish', method: 'post', data }),
  devices: (params: DeviceQuery) => request<Page<Device>>({ url: devicePath(), params }),
  device: (id: EntityId) => request<Device>({ url: devicePath(id) }),
  saveDevice: (data: DeviceWrite, id?: EntityId) =>
    request<Device>({ url: devicePath(id), method: id ? 'put' : 'post', data }),
  images: (id: EntityId) => request<ModelImage[]>({ url: devicePath(id) + '/images' }),
  addImage: (id: EntityId, data: { fileId: EntityId; sortOrder: number; version: EntityVersion }) =>
    request<ModelImage>({ url: devicePath(id) + '/images', method: 'post', data }),
  sortImage: (id: EntityId, imageId: EntityId, data: { sortOrder: number; version: EntityVersion }) =>
    request<ModelImage>({ url: devicePath(id) + '/images/' + imageId, method: 'put', data }),
  thumbnail: (id: EntityId, data: { imageId: EntityId | null; version: EntityVersion }) =>
    request<Device>({ url: devicePath(id) + '/thumbnail', method: 'put', data }),
  removeImage: (id: EntityId, imageId: EntityId, version: EntityVersion) =>
    request<Device>({ url: devicePath(id) + '/images/' + imageId, method: 'delete', params: { version } }),
  compatibility: (id: EntityId) => request<Compatibility[]>({ url: devicePath(id) + '/compatibility' }),
  setCompatibility: (id: EntityId, softwareVersionId: EntityId, description: string) =>
    request<Compatibility[]>({ url: devicePath(id) + '/compatibility/' + softwareVersionId, method: 'put', data: { description } }),
  removeCompatibility: (id: EntityId, softwareVersionId: EntityId) =>
    request<Compatibility[]>({ url: devicePath(id) + '/compatibility/' + softwareVersionId, method: 'delete' }),
  installed: (id: EntityId, params: PageQuery) =>
    request<Page<InstalledDevice>>({ url: devicePath(id) + '/installed-devices', params }),
  deviceIssues: (id: EntityId, params: PageQuery) =>
    request<Page<IssueLink>>({ url: devicePath(id) + '/issues', params }),
}
