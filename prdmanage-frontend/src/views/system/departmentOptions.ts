import type { DepartmentNode } from '../../api/system'

export interface DepartmentOption {
  id: string
  label: string
  ancestorIds: readonly string[]
  depth: number
  node: DepartmentNode
}

export function flattenDepartments(nodes: DepartmentNode[], prefix = '', ancestorIds: readonly string[] = []): DepartmentOption[] {
  return nodes.flatMap(node => {
    const label = prefix ? `${prefix} / ${node.name}` : node.name
    return [{ id: node.id, label, ancestorIds, depth: ancestorIds.length, node },
      ...flattenDepartments(node.children, label, [...ancestorIds, node.id])]
  })
}
