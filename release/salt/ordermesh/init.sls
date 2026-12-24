# Desired state of one host: which version of each service is installed and running.
{% set versions = salt['pillar.get']('versions', {}) %}

ordermesh-probe:
  pkg.installed: []

{% for svc in ['order', 'payment', 'inventory', 'shipping'] %}
ordermesh-{{ svc }}:
  pkg.installed:
    - version: '{{ versions.get(svc, "1.0.0") }}'

{{ svc }}-running:
  cmd.run:
    - name: ordermeshctl start {{ svc }}
    - unless: ordermeshctl status {{ svc }}
    - require:
      - pkg: ordermesh-{{ svc }}
{% endfor %}
