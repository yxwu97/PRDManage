import type { AccountOption } from '../../api/system'
import type { EntityId } from '../../utils/decimalString'

const knownPeople = new Map<EntityId, AccountOption>()

export function getKnownPerson(userId: EntityId) {
  return knownPeople.get(userId)
}

export function rememberPeople(people: AccountOption[]) {
  for (const person of people) {
    if (person.userNo) knownPeople.set(person.userId, person)
  }
}

export function clearKnownPeople() {
  knownPeople.clear()
}
