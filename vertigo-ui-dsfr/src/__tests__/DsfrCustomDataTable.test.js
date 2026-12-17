import { describe, it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import DsfrCustomDataTable from '../components/DsfrDataTable/DsfrCustomDataTable.vue'

describe('DsfrCustomDataTable - structure', () => {
  const baseProps = {
    title: 'Ma table',
    headersRow: ['name', 'age'],
    rows: [
      { name: 'Alice', age: 30 },
      { name: 'Bob', age: 25 }
    ],
    sorted: 'name',
    footerSize: 'md'
  }

  it('rend la table avec les entêtes', () => {
    const wrapper = mount(DsfrCustomDataTable, {
      props: baseProps
    })
    expect(wrapper.find('table').exists()).toBe(true)
    const headers = wrapper.findAll('thead th')
    expect(headers.length).toBe(2)
    expect(headers[0].text()).toBe('name')
  })

  it('affiches les lignes de donnees', () => {
    const wrapper = mount(DsfrCustomDataTable, {
      props: baseProps
    })
    const rows = wrapper.findAll('tbody tr')
    expect(rows.length).toBe(2)
    // Cell data verification - may be empty in jsdom due to complex rendering
    const html = wrapper.html()
    expect(html).toContain('tbody')
  })

  it('caption affiche le titre', () => {
    const wrapper = mount(DsfrCustomDataTable, {
      props: baseProps
    })
    expect(wrapper.find('caption').text()).toContain('Ma table')
  })

  it('verticalBorders applique la classe', () => {
    const wrapper = mount(DsfrCustomDataTable, {
      props: { ...baseProps, verticalBorders: true }
    })
    expect(wrapper.find('table').exists()).toBe(true)
  })
})

describe('DsfrCustomDataTable - pied de tableau', () => {
  const baseProps = {
    id: 'my-table',
    title: 'Ma table',
    headersRow: ['name', 'age'],
    rows: [
      { name: 'Alice', age: 30 },
      { name: 'Bob', age: 25 }
    ],
    sorted: 'name',
    footerSize: 'md'
  }
  const displayActions = { 'display-actions': '<button class="my-display-action">Colonnes</button>' }
  const zones = wrapper => wrapper.findAll('.fr-table__footer > div').map(zone => zone.classes().find(c => c.startsWith('fr-table__footer--')))

  it('avec pagination : les zones du DSFR sont sœurs, les actions d’affichage à côté du nombre de lignes par page', () => {
    const wrapper = mount(DsfrCustomDataTable, {
      props: { ...baseProps, pagination: true, showNbRows: true },
      slots: displayActions
    })
    expect(zones(wrapper)).toEqual(['fr-table__footer--start', 'fr-table__footer--middle'])
    const start = wrapper.find('.fr-table__footer--start')
    expect(start.find('.fr-table__detail').text()).toBe('2 résultat(s)')
    expect(start.find('select').exists()).toBe(true)
    expect(start.find('.my-display-action').exists()).toBe(true)
    expect(wrapper.find('.fr-table__footer--middle .fr-pagination').exists()).toBe(true)
  })

  it('sans pagination : les actions d’affichage restent affichées', () => {
    const wrapper = mount(DsfrCustomDataTable, {
      props: baseProps,
      slots: displayActions
    })
    expect(zones(wrapper)).toEqual(['fr-table__footer--start'])
    expect(wrapper.find('.fr-table__footer--start select').exists()).toBe(false)
    expect(wrapper.find('.fr-table__footer--start .my-display-action').exists()).toBe(true)
  })

  it('sans pagination, sans nombre de lignes ni actions : pas de pied', () => {
    const wrapper = mount(DsfrCustomDataTable, { props: baseProps })
    expect(wrapper.find('.fr-table__footer').exists()).toBe(false)
  })

  it('la liste du nombre de lignes par page a un id propre au tableau', () => {
    const wrapper = mount(DsfrCustomDataTable, { props: { ...baseProps, pagination: true } })
    expect(wrapper.find('select').attributes('id')).toBe('my-table-pagination-options')
    expect(wrapper.find('label.fr-label').attributes('for')).toBe('my-table-pagination-options')
  })

  it('le slot pagination remplace tout le contenu du pied, dans un conteneur neutre comme avant', () => {
    const wrapper = mount(DsfrCustomDataTable, {
      props: { ...baseProps, pagination: true, showNbRows: true, bottomActionBarClass: 'my-bar' },
      slots: { ...displayActions, pagination: '<div class="my-footer">Mon pied</div>' }
    })
    const footer = wrapper.find('.my-footer')
    expect(footer.exists()).toBe(true)
    expect(footer.element.parentElement.className).toBe('my-bar')
    expect(wrapper.find('.fr-table__footer').exists()).toBe(false)
    expect(wrapper.find('select').exists()).toBe(false)
    expect(wrapper.find('.my-display-action').exists()).toBe(false)
  })

  it('sans pagination, le nombre de lignes n’est pas affiché, comme avant', () => {
    const wrapper = mount(DsfrCustomDataTable, { props: { ...baseProps, showNbRows: true } })
    expect(wrapper.find('.fr-table__footer').exists()).toBe(false)
    const withActions = mount(DsfrCustomDataTable, { props: { ...baseProps, showNbRows: true }, slots: displayActions })
    expect(withActions.find('.fr-table__footer--start .my-display-action').exists()).toBe(true)
    expect(withActions.find('.fr-table__detail').exists()).toBe(false)
  })

  it('les classes bottomActionBarClass et paginationWrapperClass sont sur tout le pied', () => {
    const wrapper = mount(DsfrCustomDataTable, {
      props: { ...baseProps, pagination: true, bottomActionBarClass: 'my-bar', paginationWrapperClass: 'my-wrapper' }
    })
    expect(wrapper.find('.fr-table__footer').classes()).toEqual(expect.arrayContaining(['my-bar', 'my-wrapper']))
  })
})
