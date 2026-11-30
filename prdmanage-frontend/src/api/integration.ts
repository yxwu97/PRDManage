import { request } from '../utils/http'
import type { EntityId, EntityVersion } from '../utils/decimalString'
import type { Page } from './system'
import type { PageQuery } from './rd'

export type ProjectType = 'LIBRARY' | 'ARCHIVE' | 'FIXED_ASSET' | 'OTHER'
export type ProjectStatus = 'NOT_STARTED' | 'IN_PROGRESS' | 'ACCEPTED' | 'TERMINATED'
export type ProjectAction = 'START' | 'TERMINATE' | 'ARCHIVE' | 'RESTORE'
export type DeviceStatus = 'ACTIVE' | 'DISABLED'
export type WarrantyUnit = 'DAY' | 'MONTH' | 'YEAR'

export interface ProjectFilter {
  q?: string
  status?: ProjectStatus
  projectType?: ProjectType
  archive?: 'ACTIVE' | 'ARCHIVED'
  partnerName?: string
  province?: string
  city?: string
}

export interface ProjectWrite {
  name: string
  oaCustomerNames?: string | null
  customerTypeItemId: string
  projectType: ProjectType
  partnerName: string
  province: string
  city: string
  address: string
  longitude: number | null
  latitude: number | null
  managerId: string | null
  description: string
  version?: string
}

type ProjectOptional = 'partnerName' | 'province' | 'city' | 'address' | 'description'
export interface IntegrationProject extends Omit<ProjectWrite, ProjectOptional | 'version'> {
  projectNo: string
  id: string
  customerTypeLabel: string
  managerName: string | null
  status: ProjectStatus
  acceptedOn: string | null
  archived: boolean
  archivedAt: string | null
  archivedBy: string | null
  createTime: string
  updateTime: string
  version: string
  partnerName: string | null
  province: string | null
  city: string | null
  address: string | null
  description: string | null
}

export interface MergeCandidate {
  id: EntityId
  version: EntityVersion
  projectNo: string
  name: string
  oaCustomerNames?: string | null
  status: ProjectStatus
  archived: boolean
  createTime: string
  issueCount: number
  presalesSupportCount: number
  deviceCount: number
  taskCount: number
  documentCount: number
  contactCount: number
}

export interface ProjectMergeRequest {
  targetProjectId: EntityId
  items: Pick<MergeCandidate, 'id' | 'version'>[]
}

export interface ProjectMergeResult {
  project: IntegrationProject
  mergedCount: number
  migratedIssues: number
  migratedPresalesSupports: number
  migratedDevices: number
  migratedTasks: number
  migratedDocuments: number
  migratedContacts: number
}

export interface ContactWrite {
  name: string
  jobTitle: string
  departmentName: string
  phone: string
  email: string
  officeAddress: string
  description: string
  version?: string
}

type NullableFields<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null }

export type IntegrationContact = NullableFields<ContactWrite, Exclude<keyof ContactWrite, 'name' | 'version'>> & {
  id: string
  projectId: string
  version: string
  createTime: string
  updateTime: string
}

export interface DeviceFilter {
  q?: string
  deviceModelId?: string
  serialNo?: string
  status?: DeviceStatus
  warrantyFrom?: string
  warrantyTo?: string
}

export interface InstalledDeviceWrite {
  deviceModelId: string
  name: string
  location: string
  customization: string
  installedOn: string | null
  serialNo: string
  ipAddresses: string
  status: DeviceStatus
  warrantyDuration: number | null
  warrantyUnit: WarrantyUnit
  warrantyRuleSource: string
  description: string
  version?: string
}

type DeviceOptional = 'location' | 'customization' | 'serialNo' | 'warrantyRuleSource' | 'description'
export type InstalledDevice = Omit<NullableFields<InstalledDeviceWrite, DeviceOptional>, 'ipAddresses' | 'warrantyUnit'> & {
  id: string
  projectId: string
  projectName: string
  modelName: string
  modelNo: string
  ipAddresses: string[]
  warrantyUnit: WarrantyUnit | null
  warrantyExpiresOn: string | null
  warrantyPending: boolean
  version: string
  createTime: string
  updateTime: string
}

export interface IntegrationIssueLink {
  id: string
  issueNo: string
  title: string
  type: 'REQUIREMENT' | 'BUG'
  status: 'UNASSIGNED' | 'IN_PROGRESS' | 'RESOLVED' | 'CLOSED'
  updateTime: string
}

function project(id: string) {
  return '/integration-projects/' + id
}

export const integrationApi = {
  projects: (params: ProjectFilter & PageQuery) => request<Page<IntegrationProject>>({ url: '/integration-projects', params }),
  project: (id: string) => request<IntegrationProject>({ url: project(id) }),
  saveProject: (data: ProjectWrite, id?: string) => request<IntegrationProject>({
    method: id ? 'put' : 'post', url: id ? project(id) : '/integration-projects', data,
  }),
  mergePreview: (ids: EntityId[]) => {
    const params = new URLSearchParams()
    ids.forEach(id => params.append('ids', id))
    return request<MergeCandidate[]>({ url: '/integration-projects/merge-preview', params })
  },
  mergeProjects: (data: ProjectMergeRequest) => request<ProjectMergeResult>({
    method: 'post', url: '/integration-projects/merge', data,
  }),
  transition: (id: string, action: ProjectAction, version: string) => request<IntegrationProject>({
    method: 'post', url: project(id) + '/transitions', data: { action, version },
  }),
  accept: (id: string, acceptedOn: string, version: string) => request<{
    project: IntegrationProject
    calculatedCount: number
    pendingCount: number
  }>({ method: 'post', url: project(id) + '/acceptance', data: { acceptedOn, version } }),
  removeProject: (id: string, version: string) =>
    request<null>({ method: 'delete', url: project(id), params: { version } }),
  contacts: (id: string, params: PageQuery) => request<Page<IntegrationContact>>({
    url: project(id) + '/contacts', params,
  }),
  contact: (id: string, contactId: string) => request<IntegrationContact>({ url: project(id) + '/contacts/' + contactId }),
  saveContact: (id: string, data: ContactWrite, contactId?: string) => request<IntegrationContact>({
    method: contactId ? 'put' : 'post', url: project(id) + '/contacts' + (contactId ? '/' + contactId : ''), data,
  }),
  removeContact: (id: string, contactId: string, version: string) => request<null>({
    method: 'delete', url: project(id) + '/contacts/' + contactId, params: { version },
  }),
  devices: (id: string, params: DeviceFilter & PageQuery) => request<Page<InstalledDevice>>({
    url: project(id) + '/installed-devices', params,
  }),
  device: (id: string, deviceId: string) => request<InstalledDevice>({
    url: project(id) + '/installed-devices/' + deviceId,
  }),
  saveDevice: (id: string, data: InstalledDeviceWrite, deviceId?: string) => request<InstalledDevice>({
    method: deviceId ? 'put' : 'post',
    url: project(id) + '/installed-devices' + (deviceId ? '/' + deviceId : ''), data,
  }),
  removeDevice: (id: string, deviceId: string, version: string) => request<null>({
    method: 'delete', url: project(id) + '/installed-devices/' + deviceId, params: { version },
  }),
  issues: (id: string, params: PageQuery) => request<Page<IntegrationIssueLink>>({
    url: project(id) + '/issues', params,
  }),
}
